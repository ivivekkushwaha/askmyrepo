import type { Answer, IndexStatus, User } from './types'

const base = (import.meta.env.VITE_API_BASE_URL || '').replace(/\/$/, '')
export const apiUrl = (path: string) => `${base}${path}`

export class ApiError extends Error {
  constructor(message: string, public status: number) { super(message) }
}

export async function request<T>(path: string, init: RequestInit = {}): Promise<T> {
  let response: Response
  try {
    response = await fetch(apiUrl(path), { credentials: 'include', ...init, headers: { ...(init.body ? { 'Content-Type': 'application/json' } : {}), ...init.headers } })
  } catch {
    throw new ApiError('Could not connect to the API. Make sure the backend is running and reachable.', 0)
  }
  const isJson = response.headers.get('content-type')?.includes('application/json')
  if (!response.ok) {
    let message = `Request failed (${response.status}). Please try again.`
    if (isJson) {
      const body = await response.json().catch(() => null)
      if (typeof body?.error === 'string') message = body.error
      else if (typeof body?.message === 'string') message = body.message
    }
    if (response.status === 401) message = 'Please sign in with GitHub to continue.'
    if (response.status >= 500 && !isJson) message = 'Could not connect to the API. Make sure the backend is running and reachable.'
    throw new ApiError(message, response.status)
  }
  if (!isJson) {
    if (response.redirected || response.url.includes('/login')) throw new ApiError('Please sign in with GitHub to continue.', 401)
    throw new ApiError('The API returned an unexpected response. Check that the backend is running.', 0)
  }
  return response.json() as Promise<T>
}

export const getMe = () => request<User>('/me')
export const getStatus = (repoUrl: string) => request<IndexStatus>(`/repos/status?repoUrl=${encodeURIComponent(repoUrl)}`)
export const indexRepo = (repoUrl: string) => request<IndexStatus>('/repos/index', { method: 'POST', body: JSON.stringify({ repoUrl }) })
export const askRepo = (repoUrl: string, question: string) => request<Answer>('/ask', { method: 'POST', body: JSON.stringify({ repoUrl, question }) })
export const logout = () => fetch(apiUrl('/logout'), { method: 'POST', credentials: 'include' })

export function normalizeRepo(value: string): string | null {
  try {
    const url = new URL(value.trim())
    const parts = url.pathname.split('/').filter(Boolean)
    if (url.protocol !== 'https:' || url.hostname.toLowerCase() !== 'github.com' || parts.length !== 2 || url.username || url.password || url.port) return null
    const repo = parts[1].replace(/\.git$/, '')
    if (!/^[A-Za-z0-9_.-]+$/.test(parts[0]) || !/^[A-Za-z0-9_.-]+$/.test(repo)) return null
    return `https://github.com/${parts[0]}/${repo}`
  } catch { return null }
}

export function sourceUrl(repoUrl: string, path: string, start: number, end: number): string {
  return `${repoUrl}/blob/HEAD/${path.split('/').map(encodeURIComponent).join('/')}#L${start}-L${end}`
}
