import { BookOpen, Boxes, CircleHelp, Code2, ExternalLink, Github, GitBranch, LogOut, PanelLeft, Sparkles } from 'lucide-react'
import type { ReactNode } from 'react'
import type { User } from '../types'
import { apiUrl } from '../api'

export function Logo({ small = false }: { small?: boolean }) {
  return <span className={`logo-mark ${small ? 'logo-small' : ''}`} aria-hidden="true"><Code2 size={small ? 16 : 19} strokeWidth={2.2} /></span>
}

export function Shell({ children, user, onLogout }: { children: ReactNode; user?: User; onLogout: () => void }) {
  return <div className="app-shell">
    <aside className="sidebar">
      <a className="brand" href="/"><Logo /><span>askmyrepo<span className="brand-dot">.</span></span></a>
      <div className="side-label">WORKSPACE</div>
      <div className="side-active"><Sparkles size={16} /><span>Ask your repo</span></div>
      <div className="sidebar-bottom">
        <div className="sidebar-note"><GitBranch size={15} /><span>Built for the curious.</span></div>
        <a className="side-link" href="https://docs.github.com/en/repositories" target="_blank" rel="noreferrer"><BookOpen size={15} /> GitHub docs <ExternalLink size={12} /></a>
      </div>
    </aside>
    <div className="main-shell">
      <header className="topbar">
        <div className="breadcrumb"><PanelLeft size={16} className="muted-icon" /><span className="crumb-separator">/</span><span>Workspace</span><span className="crumb-separator">/</span><strong>Ask your repo</strong></div>
        <div className="top-actions">
          {user && <div className="quotas"><span><b>{user.asksLeft}</b> asks left</span><span className="quota-divider" /><span><b>{user.indexesLeft}</b> indexes left</span></div>}
          <a className="help-link" href="https://docs.github.com/en/repositories" target="_blank" rel="noreferrer" aria-label="GitHub repository documentation"><CircleHelp size={17} /></a>
          <span className="top-divider" />
          {user ? <div className="user-menu"><img src={user.avatar} alt="" /><span>{user.login}</span><button onClick={onLogout} title="Sign out" aria-label="Sign out"><LogOut size={15} /></button></div> : <a className="top-signin" href={apiUrl('/oauth2/authorization/github')}><Github size={15} /> Sign in</a>}
        </div>
      </header>
      {children}
      <footer className="footer"><span><Boxes size={14} /> Made for exploring code</span><span>Public repositories only <span className="footer-dot">·</span> Powered by your codebase</span></footer>
    </div>
  </div>
}
