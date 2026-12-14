import { useCallback, useState } from "react";
import { ApiError, type Problem } from "../api/problem.ts";

const UNREACHABLE: Problem = { type: "about:blank", title: "The server could not be reached", status: 0 };

/**
 * Whether a refusal says the state the screen was built from has moved on (ADR 0062): a 409 (the state changed), a 410
 * (the content was disposed of) or a 404 (the record is gone). Only the status is read, never the problem's text. A 400
 * (a wrong field) or a 403 is about the request, so the screen is not read again for it.
 */
function stateMoved(problem: Problem): boolean {
  return problem.status === 409 || problem.status === 410 || problem.status === 404;
}

/**
 * A refused action's problem and the way to hold it. Keep it in the component that stays mounted (the section, not the
 * control whose Allowed Action may turn false once the screen is read again), and show it where the control was: it then
 * outlives the control. `refuse` stores the problem of a failed call and, when the refusal says the state moved on, calls
 * `reread` once so the keys are current; it never reads at any other time (every read of some resources is an audit
 * entry).
 */
export function useRefusal(reread: () => void) {
  const [problem, setProblem] = useState<Problem | undefined>(undefined);
  const refuse = useCallback(
    (failure: unknown) => {
      const refused = failure instanceof ApiError ? failure.problem : UNREACHABLE;
      setProblem(refused);
      if (stateMoved(refused)) reread();
    },
    [reread],
  );
  return { problem, setProblem, refuse };
}

export type Refusal = ReturnType<typeof useRefusal>;

/**
 * One held refusal for a list of controls, one per record: the problem is kept with the key of the record it came from
 * (a file's id), so it shows, and marks a field invalid, only for that record. `forKey(key)` is the {@link Refusal} to
 * hand to that record's control; `key` and `problem` say what to show where the controls were.
 */
export function useKeyedRefusal(reread: () => void) {
  const held = useRefusal(reread);
  const [key, setKey] = useState<string | undefined>(undefined);
  const forKey = (own: string): Refusal => ({
    problem: key === own ? held.problem : undefined,
    setProblem: (problem) => {
      setKey(own);
      held.setProblem(problem);
    },
    refuse: (failure) => {
      setKey(own);
      held.refuse(failure);
    },
  });
  return { key, problem: held.problem, forKey };
}
