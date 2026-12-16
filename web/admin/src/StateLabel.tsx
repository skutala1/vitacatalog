import type { LifecycleState } from './api.ts';
import { STATE_LABELS } from './labels.ts';

export function StateLabel({ state }: { state: LifecycleState }) {
  return <span className={`state state-${state}`}>{STATE_LABELS[state]}</span>;
}
