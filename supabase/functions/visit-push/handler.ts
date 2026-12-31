/**
 * Tells the phones of the other person of a visit that there is something to read (DECISIONS D173, DATA_MODEL 9.10.5).
 *
 * The phone that took a step calls it with the visit's id. A message holds the kind of news and that id, nothing else: the
 * app that gets it reads the visit with its own sign-in and decides what it shows.
 *
 * Every rule is in the database. The insert into `fitness.visit_pushes` runs with the caller's sign-in, and its trigger
 * checks that the caller takes part, finds the other person and counts the messages. The server's own key does two things:
 * it reads which phones that person has, and it deletes one that Google reports as gone.
 *
 * Only web-standard APIs, so that `handler.test.ts` runs it in Node; `index.ts` is the part for the Edge Function.
 */

export interface Settings {
  /** The project's address and keys, as the platform gives them to every function. */
  url: string
  publishableKey: string
  secretKey: string
  /** The Google service account (JSON) that may send messages. The owner stores it as a secret; it is in no repository. */
  serviceAccount: () => string | undefined
  fetch?: typeof fetch
  now?: () => number
  log?: (line: string) => void
}

interface Account {
  project_id: string
  client_email: string
  private_key: string
  private_key_id?: string
}

type Kind = 'visit' | 'gym'

/** What came back from a request, read to its end. */
interface Answer {
  status: number
  ok: boolean
  text: string
}

const TOKEN_URL = 'https://oauth2.googleapis.com/token'
const SCOPE = 'https://www.googleapis.com/auth/firebase.messaging'

/**
 * How long Google keeps a message for a phone that is off. News of a visit is worth reading until the last day a visit can
 * have; a question in the gym only for a few minutes. Whether it is still true is decided on the phone.
 */
const TTL_S: Record<Kind, number> = { visit: 14 * 86_400, gym: 600 }
const TIMEOUT_MS = 8_000
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/

export function visitPush(settings: Settings): (request: Request) => Promise<Response> {
  const send = settings.fetch ?? fetch
  const now = settings.now ?? Date.now
  const log = settings.log ?? ((line: string) => console.error(line))
  let access: { token: string; until: number; of: string } | undefined

  return async (request) => {
    if (request.method !== 'POST') return refusal(405, 'post_only')
    const caller = request.headers.get('Authorization')
    if (!caller?.startsWith('Bearer ')) return refusal(401, 'not_signed_in')
    const visit = await visitIn(request)
    if (!visit) return refusal(400, 'bad_request')
    const account = read(settings.serviceAccount())
    if (!account) {
      log('visit-push: FCM_SERVICE_ACCOUNT is missing or not a service account')
      return refusal(503, 'not_set_up')
    }

    const accepted = await database('POST', 'visit_pushes?select=friend_id,kind', caller, { visit_id: visit })
    // The database's own answer: 401, or the word of the rule that refused.
    if (accepted && !accepted.ok) return new Response(accepted.text, { status: accepted.status, headers: JSON_TYPE })
    const news = json<{ friend_id: string; kind: Kind }>(accepted)
    if (!news) return refusal(502, 'unavailable')

    const found = await database('GET', `push_registrations?select=installation_id&user_id=eq.${news.friend_id}`, null)
    const phones = json<{ installation_id: string }[]>(found)
    if (!phones) {
      log(`visit-push: registrations not read, ${found?.status ?? 'no answer'}`)
      return refusal(502, 'unavailable')
    }
    await Promise.all(phones.map((phone) => tell(account, phone.installation_id, news.kind, visit)))
    return new Response(null, { status: 202 })
  }

  /** One request to the project's own API: with the caller's sign-in, or (null) with the server's key. */
  async function database(method: string, path: string, caller: string | null, body?: object): Promise<Answer | undefined> {
    const headers: Record<string, string> = {
      ...JSON_TYPE,
      apikey: caller ? settings.publishableKey : settings.secretKey,
      'Accept-Profile': 'fitness',
      'Content-Profile': 'fitness',
    }
    if (caller) {
      headers.Authorization = caller
      headers.Accept = 'application/vnd.pgrst.object+json'
      headers.Prefer = 'return=representation'
    } else if (!settings.secretKey.startsWith('sb_')) {
      headers.Authorization = `Bearer ${settings.secretKey}` // a key of the old kind is a token itself
    }
    return await attempt(`${settings.url}/rest/v1/${path}`, { method, headers, body: body ? JSON.stringify(body) : undefined })
  }

  /** Sends one message. A failure is written to the log and nothing else: the news is there when the app is opened. */
  async function tell(account: Account, phone: string, kind: Kind, visit: string): Promise<void> {
    const message = {
      message: {
        // An installation id, or the longer token that a phone with older Google services has in its place.
        ...(phone.includes(':') ? { token: phone } : { fid: phone }),
        data: { kind, visit },
        // One waiting message of each kind: the app reads all its visits anyway.
        android: { priority: 'HIGH', ttl: `${TTL_S[kind]}s`, collapse_key: kind },
      },
    }
    for (const again of [false, true]) {
      const token = await accessToken(account, again)
      if (!token) return
      const answer = await attempt(`https://fcm.googleapis.com/v1/projects/${account.project_id}/messages:send`, {
        method: 'POST',
        headers: { ...JSON_TYPE, Authorization: `Bearer ${token}` },
        body: JSON.stringify(message),
      })
      if (answer?.ok) return
      if (answer?.status === 401 && !again) continue // the token was withdrawn before its time
      const code = answer ? errorCode(answer.text) : 'no answer'
      if (code === 'UNREGISTERED') {
        await database('DELETE', `push_registrations?installation_id=eq.${encodeURIComponent(phone)}`, null)
      } else {
        log(`visit-push: message not sent, ${answer?.status ?? ''} ${code}`)
      }
      return
    }
  }

  /** A token for Google's messages, which lasts an hour and is kept for the next calls. */
  async function accessToken(account: Account, anew: boolean): Promise<string | undefined> {
    const of = `${account.client_email} ${account.private_key_id}`
    if (!anew && access && access.of === of && access.until > now()) return access.token
    let assertion: string
    try {
      assertion = await signed(account, Math.floor(now() / 1000))
    } catch {
      log('visit-push: the private key of FCM_SERVICE_ACCOUNT cannot be used')
      return undefined
    }
    const answer = await attempt(TOKEN_URL, {
      method: 'POST',
      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      body: new URLSearchParams({ grant_type: 'urn:ietf:params:oauth:grant-type:jwt-bearer', assertion }).toString(),
    })
    const got = json<{ access_token?: string; expires_in: number }>(answer)
    if (!got?.access_token) {
      log(`visit-push: no access token from Google, ${answer?.status ?? 'no answer'}`)
      return undefined
    }
    access = { token: got.access_token, until: now() + (got.expires_in - 300) * 1000, of }
    return got.access_token
  }

  /** A request that gives up after a while; undefined without an answer, also when it breaks off half-way. */
  async function attempt(url: string, init: RequestInit): Promise<Answer | undefined> {
    try {
      const answer = await send(url, { ...init, signal: AbortSignal.timeout(TIMEOUT_MS) })
      return { status: answer.status, ok: answer.ok, text: await answer.text() }
    } catch {
      return undefined
    }
  }
}

const JSON_TYPE = { 'Content-Type': 'application/json' }

function refusal(status: number, message: string): Response {
  return new Response(JSON.stringify({ message }), { status, headers: JSON_TYPE })
}

/** What a good answer holds; undefined for every other one. */
function json<T>(answer: Answer | undefined): T | undefined {
  try {
    return answer?.ok ? (JSON.parse(answer.text) as T) : undefined
  } catch {
    return undefined
  }
}

async function visitIn(request: Request): Promise<string | undefined> {
  try {
    const id = ((await request.json()) as { visit_id?: unknown }).visit_id
    return typeof id === 'string' && UUID.test(id) ? id : undefined
  } catch {
    return undefined
  }
}

function read(json: string | undefined): Account | undefined {
  try {
    const a = JSON.parse(json ?? '') as Account
    return /^[a-z0-9-]+$/.test(a.project_id) && a.client_email && a.private_key ? a : undefined
  } catch {
    return undefined
  }
}

/** Google's error answer names the reason in one of its details, e.g. UNREGISTERED or SENDER_ID_MISMATCH. */
function errorCode(body: string): string {
  try {
    const error = (JSON.parse(body) as { error?: { status?: string; details?: { errorCode?: string }[] } }).error
    return error?.details?.find((d) => d.errorCode)?.errorCode ?? error?.status ?? 'unknown'
  } catch {
    return 'unknown'
  }
}

/** The signed request for an access token (OAuth 2.0 for service accounts). */
async function signed(account: Account, nowS: number): Promise<string> {
  const text = new TextEncoder()
  const part = (value: unknown) => base64Url(text.encode(JSON.stringify(value)))
  const input = `${part({ alg: 'RS256', typ: 'JWT', kid: account.private_key_id })}.${part({
    iss: account.client_email,
    scope: SCOPE,
    aud: TOKEN_URL,
    iat: nowS,
    exp: nowS + 3600,
  })}`
  const der = Uint8Array.from(atob(account.private_key.replace(/-----[^-]+-----|\s/g, '')), (c) => c.charCodeAt(0))
  const rsa = { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' }
  const key = await crypto.subtle.importKey('pkcs8', der, rsa, false, ['sign'])
  return `${input}.${base64Url(new Uint8Array(await crypto.subtle.sign(rsa, key, text.encode(input))))}`
}

function base64Url(bytes: Uint8Array): string {
  return btoa(String.fromCharCode(...bytes)).replaceAll('+', '-').replaceAll('/', '_').replace(/=+$/, '')
}
