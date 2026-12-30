// The Edge Function `visit-push` of the dedicated project (DECISIONS D151, D173); what it does is in handler.ts.
// The secret FCM_SERVICE_ACCOUNT is set by the owner in the dashboard; the others come with the platform.
import { visitPush } from './handler.ts'

/** The project's keys are a list by name; `default` is the one that every project starts with. */
function key(list: string, old: string): string {
  const keys = JSON.parse(Deno.env.get(list) || '{}') as Record<string, string>
  return keys.default ?? Object.values(keys)[0] ?? Deno.env.get(old) ?? ''
}

Deno.serve(
  visitPush({
    url: Deno.env.get('SUPABASE_URL')!,
    publishableKey: key('SUPABASE_PUBLISHABLE_KEYS', 'SUPABASE_ANON_KEY'),
    secretKey: key('SUPABASE_SECRET_KEYS', 'SUPABASE_SERVICE_ROLE_KEY'),
    serviceAccount: () => Deno.env.get('FCM_SERVICE_ACCOUNT'),
  }),
)
