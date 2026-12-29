import type { Sandbox } from './state';
export type MockContext = { state: Sandbox; url: URL; method: string; body: Record<string, unknown>; init?: RequestInit };
export function json(data: unknown, status = 200): Response {
  if (status === 204) return new Response(null, { status });
  return new Response(JSON.stringify(data), { status, headers: { 'Content-Type': 'application/json' } });
}
