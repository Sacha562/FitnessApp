// Tests of the Edge Function `visit-push` (DATA_MODEL 19.12). They run in Node (22.18 or later, which reads TypeScript):
//   node --test supabase/functions/visit-push/handler.test.ts
// Google is always made up here, with a key pair made for the run. The last part runs against the real database rules of the
// local stack; supabase/tests/run_sync_e2e.sh starts it with the stack's address and keys, otherwise it is skipped.
import assert from 'node:assert/strict'
import { execFileSync } from 'node:child_process'
import { createPublicKey, generateKeyPairSync, randomUUID, verify } from 'node:crypto'
import { describe, test } from 'node:test'
import { visitPush, type Settings } from './handler.ts'

const VISIT = '018f2f6e-0000-7000-8000-000000000001'
const SANNE = '018f2f6e-0000-7000-8000-00000000000b'
const PHONE = 'phone-of-sanne-0001'
const keys = generateKeyPairSync('rsa', {
  modulusLength: 2048,
  privateKeyEncoding: { type: 'pkcs8', format: 'pem' },
  publicKeyEncoding: { type: 'spki', format: 'pem' },
})
const ACCOUNT = {
  type: 'service_account',
  project_id: 'fitness-test-1',
  private_key_id: 'key-1',
  private_key: keys.privateKey,
  client_email: 'push@fitness-test-1.iam.gserviceaccount.com',
}

interface Sent {
  url: string
  method: string
  headers: Record<string, string>
  body: string | undefined
}

/** Google as the function sees it: gives tokens and takes messages. [answers] are used up first, one per message. */
function google(answers: (() => Response)[] = []) {
  const messages: { phone: string; token: string; project: string; message: any }[] = [] // [token] is the sender's
  const assertions: string[] = []
  return {
    messages,
    assertions,
    answer(sent: Sent): Response | undefined {
      if (sent.url === 'https://oauth2.googleapis.com/token') {
        const form = new URLSearchParams(sent.body)
        assert.equal(form.get('grant_type'), 'urn:ietf:params:oauth:grant-type:jwt-bearer')
        assertions.push(form.get('assertion')!)
        return Response.json({ access_token: `token-${assertions.length}`, expires_in: 3599, token_type: 'Bearer' })
      }
      const project = /^https:\/\/fcm\.googleapis\.com\/v1\/projects\/([^/]+)\/messages:send$/.exec(sent.url)?.[1]
      if (!project) return undefined
      const { message } = JSON.parse(sent.body!)
      messages.push({ phone: message.fid ?? message.token, token: sent.headers.Authorization, project, message })
      return answers.shift()?.() ?? Response.json({ name: `projects/${project}/messages/1` })
    },
  }
}

function googleError(status: number, code: string): () => Response {
  return () =>
    Response.json(
      { error: { code: status, status: 'X', details: [{ '@type': 'type.googleapis.com/google.firebase.fcm.v1.FcmError', errorCode: code }] } },
      { status },
    )
}

/** The function between a made-up project and a made-up Google. */
function world(options: {
  phones?: string[]
  kind?: string
  refusal?: Response
  google?: ReturnType<typeof google>
  settings?: Partial<Settings>
  down?: RegExp
  /** The answers of these addresses start well and break off. */
  cut?: RegExp
} = {}) {
  const requests: Sent[] = []
  const lines: string[] = []
  const g = options.google ?? google()
  let phones = options.phones ?? [PHONE]
  let nowMs = 1_800_000_000_000
  const handler = visitPush({
    url: 'https://project.example',
    publishableKey: 'sb_publishable_test',
    secretKey: 'sb_secret_test',
    serviceAccount: () => JSON.stringify(ACCOUNT),
    now: () => nowMs,
    log: (line) => lines.push(line),
    fetch: (async (url: string, init: RequestInit) => {
      const sent: Sent = { url, method: init.method!, headers: init.headers as Record<string, string>, body: init.body as string | undefined }
      requests.push(sent)
      if (options.down?.test(url)) throw new TypeError('fetch failed')
      if (options.cut?.test(url)) return new Response(new ReadableStream({ pull: (rest) => rest.error(new TypeError('terminated')) }), { status: 200 })
      const fromGoogle = g.answer(sent)
      if (fromGoogle) return fromGoogle
      if (url === 'https://project.example/rest/v1/visit_pushes?select=friend_id,kind') {
        return options.refusal?.clone() ?? Response.json({ friend_id: SANNE, kind: options.kind ?? 'visit' }, { status: 201 })
      }
      if (url === `https://project.example/rest/v1/push_registrations?select=installation_id&user_id=eq.${SANNE}`) {
        return Response.json(phones.map((installation_id) => ({ installation_id })))
      }
      const gone = /^https:\/\/project\.example\/rest\/v1\/push_registrations\?installation_id=eq\.(.+)$/.exec(url)?.[1]
      if (gone && sent.method === 'DELETE') {
        phones = phones.filter((p) => p !== decodeURIComponent(gone))
        return new Response(null, { status: 204 })
      }
      throw new Error(`unexpected request ${sent.method} ${url}`)
    }) as typeof fetch,
    ...options.settings,
  })
  return {
    requests,
    lines,
    google: g,
    phones: () => phones,
    later: (ms: number) => (nowMs += ms),
    call: (body: unknown = { visit_id: VISIT }, headers: Record<string, string> = { Authorization: 'Bearer robins-sign-in' }) =>
      handler(new Request('https://project.example/functions/v1/visit-push', {
        method: 'POST',
        headers,
        body: typeof body === 'string' ? body : JSON.stringify(body),
      })),
  }
}

describe('a message', () => {
  test('goes to every phone of the friend and says only what kind of news there is and of which visit', async () => {
    const w = world({ phones: [PHONE, 'phone-of-sanne-0002'] })
    const answer = await w.call()
    assert.equal(answer.status, 202)
    assert.equal(await answer.text(), '')
    assert.deepEqual(w.google.messages.map((m) => m.phone).sort(), [PHONE, 'phone-of-sanne-0002'])
    assert.deepEqual(w.google.messages[0].message, {
      fid: w.google.messages[0].phone,
      data: { kind: 'visit', visit: VISIT },
      android: { priority: 'HIGH', ttl: '1209600s', collapse_key: 'visit' },
    })
    assert.equal(w.google.messages[0].project, 'fitness-test-1')
    assert.deepEqual(w.lines, [])
  })

  test('goes to a phone with older Google services by its token', async () => {
    const token = `cAbCdEfGhIjKlMnOpQrStU:APA91b${'x_-9'.repeat(33)}`
    const w = world({ phones: [token], google: google([googleError(404, 'UNREGISTERED')]) })
    await w.call()
    assert.equal(w.google.messages[0].message.token, token)
    assert.equal('fid' in w.google.messages[0].message, false)
    assert.deepEqual(w.phones(), [])
  })

  test('in the gym lasts ten minutes', async () => {
    const w = world({ kind: 'gym' })
    await w.call()
    assert.deepEqual(w.google.messages[0].message.data, { kind: 'gym', visit: VISIT })
    assert.deepEqual(w.google.messages[0].message.android, { priority: 'HIGH', ttl: '600s', collapse_key: 'gym' })
  })

  test('is not needed when the friend has no phone with messages, and the caller does not learn it', async () => {
    const w = world({ phones: [] })
    const answer = await w.call()
    assert.equal(answer.status, 202)
    assert.equal(await answer.text(), '')
    assert.equal(w.google.assertions.length, 0)
  })
})

describe('the two keys', () => {
  test('the caller asks under their own name, and only the reading of phones uses the key of the server', async () => {
    const w = world()
    await w.call()
    const [ask, read] = w.requests
    assert.equal(ask.method, 'POST')
    assert.equal(ask.headers.Authorization, 'Bearer robins-sign-in')
    assert.equal(ask.headers.apikey, 'sb_publishable_test')
    assert.equal(ask.headers['Content-Profile'], 'fitness')
    assert.deepEqual(JSON.parse(ask.body!), { visit_id: VISIT })
    assert.equal(read.method, 'GET')
    assert.equal(read.headers.apikey, 'sb_secret_test')
    assert.equal(read.headers.Authorization, undefined)
    assert.equal(read.headers['Accept-Profile'], 'fitness')
    // Google sees neither of them.
    const toGoogle = JSON.stringify(w.requests.slice(2))
    for (const secret of ['robins-sign-in', 'sb_secret_test', 'sb_publishable_test', SANNE]) assert.ok(!toGoogle.includes(secret))
  })

  test('a key of the old kind is also the sign-in', async () => {
    const w = world({ settings: { secretKey: 'eyJhbGciOiJIUzI1NiJ9.old.key' } })
    await w.call()
    assert.equal(w.requests[1].headers.Authorization, 'Bearer eyJhbGciOiJIUzI1NiJ9.old.key')
    assert.equal(w.requests[1].headers.apikey, 'eyJhbGciOiJIUzI1NiJ9.old.key')
  })

  test('Google gets a request signed with the account of the project', async () => {
    const w = world()
    await w.call()
    const [head, claims, signature] = w.google.assertions[0].split('.')
    const decode = (part: string) => JSON.parse(Buffer.from(part, 'base64url').toString())
    assert.deepEqual(decode(head), { alg: 'RS256', typ: 'JWT', kid: 'key-1' })
    assert.deepEqual(decode(claims), {
      iss: 'push@fitness-test-1.iam.gserviceaccount.com',
      scope: 'https://www.googleapis.com/auth/firebase.messaging',
      aud: 'https://oauth2.googleapis.com/token',
      iat: 1_800_000_000,
      exp: 1_800_003_600,
    })
    assert.ok(verify('sha256', Buffer.from(`${head}.${claims}`), createPublicKey(keys.publicKey), Buffer.from(signature, 'base64url')))
    assert.equal(w.google.messages[0].token, 'Bearer token-1')
  })

  test('one token serves the calls of almost an hour', async () => {
    const w = world()
    await w.call()
    w.later(50 * 60_000)
    await w.call()
    assert.equal(w.google.assertions.length, 1)
    w.later(10 * 60_000)
    await w.call()
    assert.deepEqual(w.google.messages.map((m) => m.token), ['Bearer token-1', 'Bearer token-1', 'Bearer token-2'])
  })

  test('another account, set while the function runs, gets its own token', async () => {
    let account = ACCOUNT
    const w = world({ settings: { serviceAccount: () => JSON.stringify(account) } })
    await w.call()
    account = { ...ACCOUNT, private_key_id: 'key-2' }
    await w.call()
    assert.equal(w.google.assertions.length, 2)
  })
})

describe('what Google answers', () => {
  test('a phone that is gone is forgotten, and the others keep theirs', async () => {
    const w = world({ phones: [PHONE, 'phone-of-sanne-0002'], google: google([googleError(404, 'UNREGISTERED')]) })
    assert.equal((await w.call()).status, 202)
    assert.equal(w.phones().length, 1)
    assert.ok(!w.phones().includes(w.google.messages[0].phone))
    const del = w.requests.find((r) => r.method === 'DELETE')!
    assert.equal(del.headers.apikey, 'sb_secret_test')
    assert.deepEqual(w.lines, [])
  })

  for (const [status, code] of [[400, 'INVALID_ARGUMENT'], [403, 'SENDER_ID_MISMATCH'], [404, 'NOT_FOUND'], [429, 'QUOTA_EXCEEDED'], [503, 'UNAVAILABLE']] as const) {
    test(`${status} ${code} is written down, and the phone stays`, async () => {
      const w = world({ google: google([googleError(status, code)]) })
      assert.equal((await w.call()).status, 202)
      assert.deepEqual(w.phones(), [PHONE])
      assert.equal(w.google.messages.length, 1)
      assert.deepEqual(w.lines, [`visit-push: message not sent, ${status} ${code}`])
    })
  }

  test('an answer that is no JSON is no reason to forget a phone', async () => {
    const w = world({ google: google([() => new Response('<html>UNREGISTERED</html>', { status: 404 })]) })
    await w.call()
    assert.deepEqual(w.phones(), [PHONE])
    assert.deepEqual(w.lines, ['visit-push: message not sent, 404 unknown'])
  })

  test('a token that was withdrawn is replaced once', async () => {
    const w = world({ google: google([googleError(401, 'THIRD_PARTY_AUTH_ERROR')]) })
    await w.call()
    assert.deepEqual(w.google.messages.map((m) => m.token), ['Bearer token-1', 'Bearer token-2'])
    assert.deepEqual(w.lines, [])
    const never = world({ google: google([googleError(401, 'A'), googleError(401, 'B')]) })
    await never.call()
    assert.equal(never.google.messages.length, 2)
    assert.deepEqual(never.lines, ['visit-push: message not sent, 401 B'])
  })

  test('no answer from Google leaves a line and no error for the caller', async () => {
    const w = world({ down: /googleapis/ })
    assert.equal((await w.call()).status, 202)
    assert.deepEqual(w.lines, ['visit-push: no access token from Google, no answer'])
  })

  test('an answer that breaks off is as good as none', async () => {
    const w = world({ cut: /oauth2/ })
    assert.equal((await w.call()).status, 202)
    assert.deepEqual(w.lines, ['visit-push: no access token from Google, no answer'])
    const halfway = world({ cut: /messages:send/ })
    assert.equal((await halfway.call()).status, 202)
    assert.deepEqual(halfway.phones(), [PHONE])
    assert.deepEqual(halfway.lines, ['visit-push: message not sent,  no answer'])
  })
})

describe('a call that is refused', () => {
  const nothingAsked = async (w: ReturnType<typeof world>, answer: Response, status: number, message: string) => {
    assert.equal(answer.status, status)
    assert.deepEqual(await answer.json(), { message })
    assert.equal(w.requests.length, 0)
  }

  test('without a sign-in, a visit or the right method', async () => {
    const w = world()
    await nothingAsked(w, await w.call(undefined, {}), 401, 'not_signed_in')
    await nothingAsked(w, await w.call(undefined, { Authorization: 'Basic abc' }), 401, 'not_signed_in')
    for (const body of ['', 'null', '[]', '{}', { visit_id: 7 }, { visit_id: 'x' }, { visit_id: `${VISIT}&user_id=eq.1` }, { visit_id: `${VISIT}\n` }]) {
      await nothingAsked(w, await w.call(body), 400, 'bad_request')
    }
    const get = await visitPush({ url: '', publishableKey: '', secretKey: '', serviceAccount: () => undefined })(new Request('https://project.example/'))
    assert.equal(get.status, 405)
  })

  test('before the owner has set the account of Google', async () => {
    for (const secret of [undefined, '', '{}', 'not json', JSON.stringify({ ...ACCOUNT, private_key: '' }), JSON.stringify({ ...ACCOUNT, project_id: '../x' })]) {
      const w = world({ settings: { serviceAccount: () => secret } })
      await nothingAsked(w, await w.call(), 503, 'not_set_up')
      assert.deepEqual(w.lines, ['visit-push: FCM_SERVICE_ACCOUNT is missing or not a service account'])
    }
  })

  test('by the database: its status and word go to the phone, and nothing is sent', async () => {
    for (const [status, message] of [[404, 'no_visit'], [429, 'too_many_pushes'], [401, 'JWT expired']] as const) {
      const w = world({ refusal: Response.json({ code: `PT${status}`, message }, { status }) })
      const answer = await w.call()
      assert.equal(answer.status, status)
      assert.equal(((await answer.json()) as { message: string }).message, message)
      assert.equal(w.requests.length, 1)
    }
  })

  test('while the database cannot be reached', async () => {
    const w = world({ down: /visit_pushes/ })
    assert.equal((await w.call()).status, 502)
    const halfway = world({ down: /push_registrations/ })
    assert.equal((await halfway.call()).status, 502)
    assert.deepEqual(halfway.lines, ['visit-push: registrations not read, no answer'])
  })

  test('when an answer of the database breaks off or says something else', async () => {
    for (const cut of [/visit_pushes/, /push_registrations/]) {
      const w = world({ cut })
      const answer = await w.call()
      assert.equal(answer.status, 502)
      assert.deepEqual(await answer.json(), { message: 'unavailable' })
      assert.equal(w.google.messages.length, 0)
    }
    const page = world({ refusal: new Response('<html>', { status: 200 }) })
    assert.equal((await page.call()).status, 502)
  })

  test('a key that cannot be used stays out of the log', async () => {
    const w = world({ settings: { serviceAccount: () => JSON.stringify({ ...ACCOUNT, private_key: '-----BEGIN PRIVATE KEY-----\nbm90IGEga2V5\n-----END PRIVATE KEY-----\n' }) } })
    assert.equal((await w.call()).status, 202)
    assert.deepEqual(w.lines, ['visit-push: the private key of FCM_SERVICE_ACCOUNT cannot be used'])
  })
})

test('index.ts takes its settings from the platform', async () => {
  const env: Record<string, string> = {
    SUPABASE_URL: 'https://project.example',
    SUPABASE_PUBLISHABLE_KEYS: JSON.stringify({ web: 'sb_publishable_web', default: 'sb_publishable_default' }),
    SUPABASE_SECRET_KEYS: JSON.stringify({ other: 'sb_secret_other' }),
    SUPABASE_ANON_KEY: 'old-anon',
    SUPABASE_SERVICE_ROLE_KEY: 'old-service',
    FCM_SERVICE_ACCOUNT: JSON.stringify(ACCOUNT),
  }
  let handler: ((request: Request) => Promise<Response>) | undefined
  const seen: string[] = []
  const real = globalThis.fetch
  Object.assign(globalThis, {
    Deno: { env: { get: (name: string) => env[name] }, serve: (h: typeof handler) => (handler = h) },
    fetch: async (url: string, init: RequestInit) => {
      seen.push((init.headers as Record<string, string>).apikey)
      return url.includes('visit_pushes') ? Response.json({ friend_id: SANNE, kind: 'visit' }) : Response.json([])
    },
  })
  try {
    const call = () => handler!(new Request('https://project.example', { method: 'POST', headers: { Authorization: 'Bearer a' }, body: JSON.stringify({ visit_id: VISIT }) }))
    await import('./index.ts')
    assert.equal((await call()).status, 202)
    delete env.SUPABASE_PUBLISHABLE_KEYS
    delete env.SUPABASE_SECRET_KEYS
    await import(`./index.ts?${'old-keys'}`)
    assert.equal((await call()).status, 202)
    assert.deepEqual(seen, ['sb_publishable_default', 'sb_secret_other', 'old-anon', 'old-service'])
  } finally {
    globalThis.fetch = real
    delete (globalThis as { Deno?: unknown }).Deno
  }
})

// ------------------------------------------------------------------------------------------- the real rules

const STACK = { url: process.env.VISIT_PUSH_URL ?? '', key: process.env.VISIT_PUSH_KEY ?? '', secret: process.env.VISIT_PUSH_SECRET ?? '', old: process.env.VISIT_PUSH_OLD_SECRET ?? '' }

describe('against the local stack', { skip: STACK.url === 'http://127.0.0.1:55321' ? false : 'needs supabase/tests/run_sync_e2e.sh' }, () => {
  const sql = (statement: string) =>
    execFileSync('docker', ['exec', '-i', 'supabase_db_fitnessapp_test', 'psql', '-U', 'postgres', '-d', 'postgres', '-qAt', '-v', 'ON_ERROR_STOP=1'], { input: statement }).toString().trim()

  /** A signed-in account and its requests, as the app makes them. */
  async function person() {
    const [id, password] = [randomUUID(), randomUUID()]
    sql(`select fitness_private.e2e_create_user('${id}', '${id}@fixture.invalid', '${password}');`)
    const signIn = await fetch(`${STACK.url}/auth/v1/token?grant_type=password`, {
      method: 'POST',
      headers: { apikey: STACK.key, 'Content-Type': 'application/json' },
      body: JSON.stringify({ email: `${id}@fixture.invalid`, password }),
    })
    const token = ((await signIn.json()) as { access_token: string }).access_token
    assert.ok(token)
    const rest = async (method: string, path: string, body?: object) => {
      const answer = await fetch(`${STACK.url}/rest/v1/${path}`, {
        method,
        headers: { apikey: STACK.key, Authorization: `Bearer ${token}`, 'Content-Type': 'application/json', 'Accept-Profile': 'fitness', 'Content-Profile': 'fitness' },
        body: body && JSON.stringify(body),
      })
      return { status: answer.status, text: await answer.text() }
    }
    return { id, token, rest }
  }

  test('the friend is told, a stranger is refused, and a phone that is gone is deleted', async () => {
    const [robin, sanne, tim] = await Promise.all([person(), person(), person()])
    const [visit, phone, second] = [randomUUID(), `phone-${randomUUID()}`, `phone-${randomUUID()}`]
    sql(`insert into fitness.friends (user_id, friend_id, name) values ('${robin.id}', '${sanne.id}', 'Sanne'), ('${sanne.id}', '${robin.id}', 'Robin');`)
    const startsAt = new Date(Date.now() + 86_400_000).toISOString()
    const invite = { id: randomUUID(), visit_id: visit, kind: 'invite', friend_id: sanne.id, day: startsAt.slice(0, 10), starts_at: startsAt, minutes: 60 }
    assert.equal((await robin.rest('POST', 'visit_actions', invite)).status, 201)
    for (const id of [phone, second]) assert.equal((await sanne.rest('POST', 'push_registrations', { installation_id: id })).status, 201)
    assert.equal((await tim.rest('POST', 'push_registrations', { installation_id: `phone-${randomUUID()}` })).status, 201)

    for (const secret of [STACK.secret, STACK.old]) {
      const g = google()
      const lines: string[] = []
      const call = (as: { token: string }) => handler(new Request(`${STACK.url}/functions/v1/visit-push`, {
        method: 'POST',
        headers: { Authorization: `Bearer ${as.token}` },
        body: JSON.stringify({ visit_id: visit }),
      }))
      const handler = visitPush({
        url: STACK.url,
        publishableKey: STACK.key,
        secretKey: secret,
        serviceAccount: () => JSON.stringify(ACCOUNT),
        log: (line) => lines.push(line),
        fetch: (async (url: string, init: RequestInit) =>
          g.answer({ url, method: init.method!, headers: init.headers as Record<string, string>, body: init.body as string }) ?? fetch(url, init)) as typeof fetch,
      })
      assert.equal((await call(robin)).status, 202)
      assert.deepEqual(g.messages.map((m) => m.phone).sort(), [phone, second].sort())
      assert.equal((await call(sanne)).status, 202) // Robin has no phone with messages
      assert.equal(g.messages.length, 2)
      const refused = await call(tim)
      assert.equal(refused.status, 404)
      assert.equal(((await refused.json()) as { message: string }).message, 'no_visit')
      assert.equal((await call({ token: 'no-token' })).status, 401)
      assert.equal(g.messages.length, 2)
      assert.deepEqual(lines, [])
    }

    const gone = google([googleError(404, 'UNREGISTERED')])
    const handler = visitPush({
      url: STACK.url, publishableKey: STACK.key, secretKey: STACK.secret, serviceAccount: () => JSON.stringify(ACCOUNT),
      fetch: (async (url: string, init: RequestInit) =>
        gone.answer({ url, method: init.method!, headers: init.headers as Record<string, string>, body: init.body as string }) ?? fetch(url, init)) as typeof fetch,
    })
    await handler(new Request(STACK.url, { method: 'POST', headers: { Authorization: `Bearer ${robin.token}` }, body: JSON.stringify({ visit_id: visit }) }))
    const left = (await sanne.rest('GET', 'push_registrations?select=installation_id')).text
    assert.equal(JSON.parse(left).length, 1)
    assert.ok(!left.includes(gone.messages[0].phone))

    // Signing out takes the last one away; what Tim has nobody else can touch.
    assert.equal((await tim.rest('DELETE', `push_registrations?user_id=eq.${sanne.id}`)).status, 204)
    assert.equal(sql(`select count(*) from fitness.push_registrations where user_id = '${sanne.id}';`), '1')
    assert.equal((await sanne.rest('DELETE', `push_registrations?user_id=eq.${sanne.id}`)).status, 204)
    assert.equal(sql(`select count(*) from fitness.push_registrations where user_id = '${sanne.id}';`), '0')
    assert.equal(sql(`select count(*) from fitness.push_registrations where user_id = '${tim.id}';`), '1')
  })
})
