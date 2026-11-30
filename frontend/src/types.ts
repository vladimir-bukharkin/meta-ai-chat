// Типы контракта §5 (docs/contract.md v1.0.0)

export interface Dialog {
  id: string;
  userId: string;
  title: string;
  model: string;
  status: string;
  createdAt: string;
}

export interface Message {
  id: number;
  dialogId: string;
  role: 'user' | 'assistant' | 'tool';
  content: string;
  meta: Record<string, unknown>;
  createdAt: string;
}

export interface Widget {
  id: string;
  type: 'markdown' | 'diagram' | 'chart' | 'table' | 'code' | 'cards' | 'artifact';
  renderer: string;
  payload: unknown;
  anchor: { start: number; end: number };
}

export interface Artifact {
  id: string;
  dialogId: string;
  path: string;
  mime: string;
  size: number;
  createdAt: string;
}

export interface UsageSummary {
  dailyUsed: number;
  dailyLimit: number;
  monthlyUsed: number;
  monthlyLimit: number;
}

export interface Me {
  id: string;
  username: string;
  role: string;
}

export interface StreamEvent {
  event: string;
  data: Record<string, unknown>;
}