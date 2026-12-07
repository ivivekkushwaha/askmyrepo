export type User = { id: string | number; login: string; avatar: string; asksLeft: number; indexesLeft: number }
export type IndexState = 'QUEUED' | 'INDEXING' | 'READY' | 'FAILED'
export type IndexStatus = { state: IndexState; done: number; total: number; message: string }
export type Source = { path: string; startLine: number; endLine: number }
export type Answer = { answer: string; sources: Source[] }
export type ThreadItem = Answer & { question: string; repoUrl: string; id: string }
