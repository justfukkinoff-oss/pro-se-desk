import { useEffect, useState } from 'react';
import type {
  CaseRecord,
  ChatMessage,
  ChunkRecord,
  DeadlineRecord,
  DocumentRecord,
  ExhibitRecord,
  IssueRecord,
  MemoryRecord,
  TaskRecord,
  TimelineEvent,
} from '../types';
import { all, byCase, get } from './db';

export function useAsync<T>(loader: () => Promise<T>, deps: unknown[], initial: T) {
  const [data, setData] = useState<T>(initial);
  const [loading, setLoading] = useState(true);
  const [tick, setTick] = useState(0);

  useEffect(() => {
    let alive = true;
    setLoading(true);
    loader()
      .then((value) => {
        if (!alive) return;
        setData(value);
        setLoading(false);
      })
      .catch((err) => {
        console.error(err);
        if (alive) setLoading(false);
      });
    return () => {
      alive = false;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [...deps, tick]);

  return { data, loading, reload: () => setTick((t) => t + 1) };
}

export interface CaseBundle {
  caseRec?: CaseRecord;
  docs: DocumentRecord[];
  deadlines: DeadlineRecord[];
  tasks: TaskRecord[];
  events: TimelineEvent[];
  issues: IssueRecord[];
  exhibits: ExhibitRecord[];
  memories: MemoryRecord[];
  messages: ChatMessage[];
  chunkCount: number;
}

export async function loadCaseBundle(caseId: string): Promise<CaseBundle> {
  const [caseRec, docs, deadlines, tasks, events, issues, exhibits, memories, messages, chunks] = await Promise.all([
    get<CaseRecord>('cases', caseId),
    byCase<DocumentRecord>('documents', caseId),
    byCase<DeadlineRecord>('deadlines', caseId),
    byCase<TaskRecord>('tasks', caseId),
    byCase<TimelineEvent>('events', caseId),
    byCase<IssueRecord>('issues', caseId),
    byCase<ExhibitRecord>('exhibits', caseId),
    byCase<MemoryRecord>('memories', caseId),
    byCase<ChatMessage>('messages', caseId),
    byCase<ChunkRecord>('chunks', caseId),
  ]);
  return {
    caseRec,
    docs: docs.sort((a, b) => b.addedAt - a.addedAt),
    deadlines: deadlines.sort((a, b) => a.dueDate.localeCompare(b.dueDate)),
    tasks,
    events: events.sort((a, b) => a.date.localeCompare(b.date)),
    issues,
    exhibits: exhibits.sort((a, b) => a.label.localeCompare(b.label)),
    memories: memories.sort((a, b) => b.createdAt - a.createdAt),
    messages: messages.sort((a, b) => a.createdAt - b.createdAt),
    chunkCount: chunks.length,
  };
}

export function useCaseBundle(caseId: string) {
  return useAsync<CaseBundle>(
    () => (caseId ? loadCaseBundle(caseId) : Promise.resolve(emptyBundle())),
    [caseId],
    emptyBundle()
  );
}

export function emptyBundle(): CaseBundle {
  return {
    docs: [],
    deadlines: [],
    tasks: [],
    events: [],
    issues: [],
    exhibits: [],
    memories: [],
    messages: [],
    chunkCount: 0,
  };
}

export async function loadAllCases(): Promise<CaseRecord[]> {
  const cases = await all<CaseRecord>('cases');
  return cases.sort((a, b) => b.updatedAt - a.updatedAt);
}

export async function loadAllDeadlines(): Promise<DeadlineRecord[]> {
  const rows = await all<DeadlineRecord>('deadlines');
  return rows.sort((a, b) => a.dueDate.localeCompare(b.dueDate));
}
