export interface User {
  id: string;
  username: string;
  fullName: string;
  email?: string;
  role: string;
}

export interface AuthResponse {
  token: string;
  id: string;
  username: string;
  fullName: string;
  email?: string;
  role: string;
}

export interface DocumentMetadata {
  id: string;
  userId?: string;
  filename: string;
  fileType: string;
  fileSize: number;
  chunkCount: number;
  pageCount: number;
  uploadDate: string;
  status: string;
  summary?: string;
  suggestedQuestions?: string[];
}

export interface DocumentChunk {
  id: string;
  userId?: string;
  documentId: string;
  documentName: string;
  chunkIndex: number;
  pageNumber: number;
  content: string;
}

export interface Citation {
  citationNumber: number;
  documentId: string;
  documentName: string;
  pageNumber: number;
  chunkIndex: number;
  snippet: string;
  score: number;
}

export type ChatMode = 'qa' | 'summarize' | 'explain' | 'compare';

export interface ChatMessage {
  id: string;
  role: 'user' | 'assistant';
  content: string;
  citations?: Citation[];
  timestamp: string;
  isStreaming?: boolean;
  modelUsed?: string;
  mode?: ChatMode;
}

export interface Conversation {
  id: string;
  userId: string;
  title: string;
  documentId?: string;
  createdAt: string;
  updatedAt: string;
  messages: ChatMessage[];
}

export interface SystemStatus {
  geminiConfigured: boolean;
  model: string;
  embeddingModel: string;
  thinkingLevel?: string;
  totalDocuments: number;
  totalChunks: number;
  totalStorageBytes: number;
  status: string;
}

export interface GeminiTestResult {
  ok: boolean;
  model: string;
  embeddingModel: string;
  thinkingLevel?: string;
  latencyMs?: number;
  reply?: string;
  message: string;
}
