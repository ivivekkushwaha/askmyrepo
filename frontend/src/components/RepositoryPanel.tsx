import { AlertCircle, Check, GitBranch, Github, LoaderCircle, RefreshCw } from 'lucide-react'
import type { FormEvent } from 'react'
import type { IndexStatus } from '../types'

export function RepositoryPanel({ value, onChange, onIndex, onCheck, busy, status, statusError, authenticated, activeRepo }: {
  value: string; onChange: (value: string) => void; onIndex: (event: FormEvent) => void; onCheck: () => void; busy: boolean; status?: IndexStatus; statusError?: string; authenticated: boolean; activeRepo: string
}) {
  const running = status?.state === 'QUEUED' || status?.state === 'INDEXING'
  const percent = status && status.total > 0 ? Math.min(100, Math.max(0, Math.round(status.done / status.total * 100))) : 0
  return <section className="repo-panel" aria-labelledby="repo-title">
    <div className="panel-head"><div className="panel-title"><span className="panel-icon"><GitBranch size={17} /></span><div><h2 id="repo-title">Repository</h2><p>Connect a public GitHub repository to get started.</p></div></div><span className="step-label">STEP 01 <span>/</span> 02</span></div>
    <form onSubmit={onIndex} className="repo-form">
      <label className="sr-only" htmlFor="repo-url">GitHub repository URL</label>
      <div className="repo-input"><Github size={18} /><input id="repo-url" type="url" placeholder="https://github.com/owner/repository" value={value} onChange={e => onChange(e.target.value)} required /><span className="input-hint">PUBLIC</span></div>
      <button className="button primary" type="submit" disabled={!authenticated || busy || running}>{busy ? <LoaderCircle size={16} className="spin" /> : <span className="button-symbol">+</span>}{busy ? 'Starting...' : 'Index repository'}</button>
    </form>
    <div className="repo-meta"><span><span className="tiny-dot" /> {activeRepo ? activeRepo.replace('https://github.com/', '') : 'No repository connected'}</span><button type="button" onClick={onCheck} disabled={!authenticated || !value.trim() || busy || running}><RefreshCw size={12} /> Check status</button></div>
    {status && <div className={`status-box ${status.state.toLowerCase()}`} role="status"><div className="status-line"><span>{running ? <LoaderCircle size={15} className="spin" /> : status.state === 'READY' ? <Check size={15} /> : <AlertCircle size={15} />}<strong>{status.state === 'READY' ? 'Repository ready' : status.state === 'FAILED' ? 'Indexing failed' : status.state === 'QUEUED' ? 'Queued for indexing' : 'Indexing repository'}</strong></span><span className="status-count">{status.done} / {status.total}</span></div><p>{status.message}</p>{running && <div className="progress-track" aria-label={`Indexing progress: ${percent}%`}><span style={{ width: `${percent}%` }} /></div>}</div>}
    {statusError && <div className="inline-error" role="alert"><AlertCircle size={15} />{statusError}</div>}
  </section>
}
