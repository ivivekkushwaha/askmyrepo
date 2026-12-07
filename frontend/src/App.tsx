import { useState, type FormEvent } from 'react'
import useSWR, { useSWRConfig } from 'swr'
import { ApiError, askRepo, getMe, getStatus, indexRepo, logout, normalizeRepo } from './api'
import type { IndexStatus, ThreadItem } from './types'
import { Shell } from './components/Shell'
import { RepositoryPanel } from './components/RepositoryPanel'
import { Conversation } from './components/Conversation'

const message = (error: unknown) => error instanceof Error ? error.message : 'Something went wrong. Please try again.'

export default function App() {
  const { mutate: mutateCache } = useSWRConfig()
  const { data: user, error: sessionError, isLoading: sessionLoading, mutate: refreshUser } = useSWR('me', getMe, { shouldRetryOnError: false, revalidateOnFocus: true })
  const [repoInput, setRepoInput] = useState('')
  const [activeRepo, setActiveRepo] = useState('')
  const [repoError, setRepoError] = useState('')
  const [busy, setBusy] = useState(false)
  const [question, setQuestion] = useState('')
  const [asking, setAsking] = useState(false)
  const [askError, setAskError] = useState('')
  const [thread, setThread] = useState<ThreadItem[]>([])
  const { data: status, error: statusError, mutate: mutateStatus } = useSWR<IndexStatus, ApiError>(user && activeRepo ? ['status', activeRepo] : null, ([, repo]: [string, string]) => getStatus(repo), {
    shouldRetryOnError: false,
    refreshInterval: data => data?.state === 'QUEUED' || data?.state === 'INDEXING' ? 2500 : 0,
    revalidateOnFocus: true,
  })

  function selectRepo() {
    const repo = normalizeRepo(repoInput)
    if (!repo) { setRepoError('Enter a valid public repository URL, like https://github.com/owner/repo.'); return null }
    setRepoError('')
    setRepoInput(repo)
    if (repo !== activeRepo) { setActiveRepo(repo); setThread([]); setAskError('') }
    return repo
  }

  async function handleIndex(event: FormEvent) {
    event.preventDefault()
    const repo = selectRepo()
    if (!repo) return
    setBusy(true)
    try {
      const result = await indexRepo(repo)
      await mutateCache(['status', repo], result, { revalidate: false })
    } catch (error) { setRepoError(message(error)) }
    finally { setBusy(false); void refreshUser() }
  }

  async function handleAsk(event: FormEvent) {
    event.preventDefault()
    const text = question.trim()
    if (!activeRepo || status?.state !== 'READY' || !text || text.length > 500 || asking) return
    setAsking(true); setAskError('')
    try {
      const result = await askRepo(activeRepo, text)
      setThread(current => [...current, { ...result, question: text, repoUrl: activeRepo, id: crypto.randomUUID() }])
      setQuestion('')
    } catch (error) { setAskError(message(error)); void mutateStatus() }
    finally { setAsking(false); void refreshUser() }
  }

  async function handleLogout() {
    try { const response = await logout(); if (!response.ok) throw new Error('Could not sign out. Please try again.'); setActiveRepo(''); setThread([]); await refreshUser() }
    catch (error) { setRepoError(message(error)) }
  }

  const sessionMessage = sessionError && !(sessionError instanceof ApiError && sessionError.status === 401) ? message(sessionError) : undefined
  const statusMessage = repoError || (statusError ? statusError.status === 404 ? 'This repository has not been indexed yet. Index it to start asking questions.' : statusError.message : '')
  return <Shell user={user} onLogout={handleLogout}><main><div className="page-content"><RepositoryPanel value={repoInput} onChange={setRepoInput} onIndex={handleIndex} onCheck={() => { const repo = selectRepo(); if (repo && repo === activeRepo) void mutateStatus() }} busy={busy} status={status} statusError={statusMessage} authenticated={!!user} activeRepo={activeRepo} /><Conversation authenticated={!!user} sessionLoading={sessionLoading} sessionError={sessionMessage} ready={status?.state === 'READY' && normalizeRepo(repoInput) === activeRepo} question={question} setQuestion={setQuestion} submit={handleAsk} asking={asking} thread={thread} error={askError} /></div></main></Shell>
}
