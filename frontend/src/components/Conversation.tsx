import { ArrowDownLeft, ArrowUpRight, CornerDownLeft, FileCode2, Github, LoaderCircle, LockKeyhole, MessageSquareText, Send, Sparkles } from 'lucide-react'
import ReactMarkdown from 'react-markdown'
import remarkGfm from 'remark-gfm'
import type { FormEvent, KeyboardEvent } from 'react'
import type { ThreadItem } from '../types'
import { apiUrl, sourceUrl } from '../api'

const starters = ["How is this project structured?", "Where is authentication handled?", "How do I get started?"]

export function Conversation({ authenticated, sessionLoading, sessionError, ready, question, setQuestion, submit, asking, thread, error }: {
  authenticated: boolean; sessionLoading: boolean; sessionError?: string; ready: boolean; question: string; setQuestion: (value: string) => void; submit: (event: FormEvent) => void; asking: boolean; thread: ThreadItem[]; error?: string
}) {
  function onKeyDown(event: KeyboardEvent<HTMLTextAreaElement>) {
    if (event.key === 'Enter' && !event.shiftKey && !event.nativeEvent.isComposing && event.keyCode !== 229) { event.preventDefault(); event.currentTarget.form?.requestSubmit() }
  }
  return <section className="conversation" aria-labelledby="conversation-title">
    <div className="conversation-heading"><div><div className="eyebrow"><span className="eyebrow-dot" /> YOUR CODE, EXPLAINED</div><h1 id="conversation-title">Understand any codebase<span className="heading-period">.</span></h1><p>Ask questions, find answers, and get back to building.</p></div><span className="workspace-tag"><span /> WORKSPACE</span></div>
    <div className="workspace-grid">
      <div className="chat-card">
        <div className="chat-header"><div><span className="chat-header-icon"><MessageSquareText size={16} /></span><strong>Ask your repo</strong><span className="header-subtitle"> / Conversation</span></div><span className="chat-header-right"><span /> {ready ? 'READY TO ASK' : 'AWAITING REPOSITORY'}</span></div>
        <div className="chat-body">
          {thread.length === 0 ? <div className="empty-state"><div className="empty-illustration"><span className="illus-back"><FileCode2 size={21} /></span><span className="illus-front"><Sparkles size={21} /></span></div><h3>A little clarity goes a long way.</h3><p>Index a repository, then ask anything about the code.<br className="desktop-break" /> Answers come with sources so you can follow along.</p><div className="suggestion-label">TRY ASKING</div><div className="suggestions">{starters.map(item => <button type="button" key={item} onClick={() => setQuestion(item)}><span>{item}</span><ArrowUpRight size={14} /></button>)}</div></div> : <div className="thread">{thread.map(item => <article key={item.id} className="thread-item"><div className="question-message"><span className="question-avatar">Q</span><div><span className="message-label">YOU ASKED</span><p>{item.question}</p></div></div><div className="answer-message"><span className="answer-avatar"><Sparkles size={15} /></span><div className="answer-content"><span className="message-label">ASKMYREPO</span><div className="markdown"><ReactMarkdown remarkPlugins={[remarkGfm]}>{item.answer}</ReactMarkdown></div>{item.sources?.length > 0 && <div className="sources"><div className="sources-title">SOURCES <span>{item.sources.length}</span></div>{item.sources.map((source, index) => <a key={`${source.path}-${source.startLine}-${index}`} href={sourceUrl(item.repoUrl, source.path, source.startLine, source.endLine)} target="_blank" rel="noreferrer"><FileCode2 size={15} /><span>{source.path}</span><code>L{source.startLine}–L{source.endLine}</code><ArrowUpRight size={14} /></a>)}</div>}</div></div></article>)}</div>}
          {asking && <div className="thinking"><LoaderCircle size={15} className="spin" /> Looking through the repository...</div>}
          {error && <div className="chat-error" role="alert">{error}</div>}
        </div>
        <div className="composer-wrap">
          {!authenticated && !sessionLoading && <div className="auth-prompt"><div className="auth-icon"><LockKeyhole size={16} /></div><div><strong>{sessionError ? 'Connect to get started' : 'Sign in to start exploring'}</strong><p>{sessionError || 'Connect your GitHub account to index repos and ask questions.'}</p></div><a href={apiUrl('/oauth2/authorization/github')} className="button auth-button"><Github size={15} /> Continue with GitHub <ArrowUpRight size={14} /></a></div>}
          <form className="composer" onSubmit={submit}><label htmlFor="question" className="sr-only">Ask a question about this repository</label><textarea id="question" placeholder="Ask a question about this repository..." maxLength={500} rows={2} value={question} onChange={e => setQuestion(e.target.value)} onKeyDown={onKeyDown} disabled={!authenticated || !ready || asking} /><div className="composer-bottom"><span>{question.length}/500 <span className="composer-separator">·</span> <CornerDownLeft size={13} /> Enter to send</span><button className="send-button" aria-label="Send question" disabled={!authenticated || !ready || asking || !question.trim()}><Send size={16} /></button></div></form>
          <div className="composer-foot"><span><LockKeyhole size={12} /> Your questions stay in this session</span><span>Answers are grounded in your repo <ArrowDownLeft size={12} /></span></div>
        </div>
      </div>
      <aside className="guide"><div className="guide-title">THE WORKFLOW <span>↗</span></div><h2>From repository<br />to revelation.</h2><p className="guide-intro">Everything you need to get familiar with a codebase, in three simple steps.</p><div className="guide-steps"><div><span className="guide-number">01</span><div><h3>Connect a repository</h3><p>Paste the URL of any public GitHub repository.</p></div></div><div><span className="guide-number">02</span><div><h3>Let it index</h3><p>We process the code so it&apos;s ready to search.</p></div></div><div><span className="guide-number">03</span><div><h3>Ask away</h3><p>Get clear answers with links back to the source.</p></div></div></div><div className="guide-foot"><span><FileCode2 size={16} /></span><p><strong>Answers with context.</strong><br />Always know where the answer came from.</p></div></aside>
    </div>
  </section>
}
