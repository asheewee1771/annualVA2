import { useState } from "react";
import { ApiError, type Problem } from "../api/problem.ts";

const UNREACHABLE: Problem = { type: "about:blank", title: "The server could not be reached", status: 0 };

/**
 * Whether a refusal says the state the screen was built from has moved on (ADR 0062): a 409 (the state changed), a 410
 * (the content was disposed of), a 404 (the record is gone) or a 403 (a role, ownership or segregation-of-duties check
 * the view's `allowed` key stands for, so the key was stale). A 403 that is only about the request's credentials, a
 * stale CSRF token or a sign-in that must be fresh (the client already handles both), moves nothing, so the screen is
 * not read again for it. Only the status and the problem's `type` are read, never its text. A 400 (a wrong field) is
 * about the request too.
 */
function stateMoved(problem: Problem): boolean {
  if (problem.status === 403) return !isCredentialRefusal(problem);
  return problem.status === 409 || problem.status === 410 || problem.status === 404;
}

function isCredentialRefusal(problem: Problem): boolean {
  return problem.type.endsWith("/csrf-rejected") || problem.type.endsWith("/step-up-required");
}

/** What a control is given to report a refused action: the problem to show, and the two ways to change it. */
export interface Refusal {
  /** The record this control's refusals are held for; none for an action with no record of its own. */
  key: string | undefined;
  /** The problem of this control's last refused action, until it is tried again. */
  problem: Problem | undefined;
  /**
   * Keeps the problem of a failed call (any failure; one that is not an `ApiError` reads as the server being
   * unreachable) and, when the refusal says the state moved on, reads the screen again once. Returns whether it did, so a
   * caller that reads anyway after its own call does not read twice.
   */
  refuse: (failure: unknown) => boolean;
  /** Shows a problem the browser found itself (early feedback on a chosen file), or forgets this control's problem when there is none; never reads the screen again. */
  show: (problem: Problem | undefined) => void;
  /** Forgets the problem if it is this control's: the action is being tried again. Another record's problem stays. */
  clear: () => void;
}

/** The refusal on hold: whose it is (`key`, with a `label` to name it where the control is not), and its problem. */
export interface Held {
  key: string | undefined;
  label: string | undefined;
  problem: Problem;
}

/**
 * The one way a screen holds a refused action's problem and catches up with the server. Keep it in the component that
 * stays mounted (the section, the list, the screen), not in a control whose Allowed Action may turn false once the screen
 * is read again, and show the problem where the control was: it then outlives the control. The result is the {@link
 * Refusal} of an action with no record of its own; `forKey(key, label, own)` is the Refusal of one record's action in a list
 * (a file, a Finding), whose problem then shows, and marks a field invalid, only for that record, and `held` says what is
 * on hold for the places that show it away from its record. One problem is held at a time: a new refusal replaces it.
 * `reread` (or the record's own, when `forKey` is given one) is called once after a refusal that says the state moved,
 * and never at any other time (`forKey` and the Refusals it builds are new each render: do not memoise on them), since every read of some resources is an audit entry.
 */
export function useRefusal(reread: (key: string | undefined) => void) {
  const [held, setHeld] = useState<Held | undefined>(undefined);
  function forKey(key?: string, label?: string, own?: () => void): Refusal {
    const clear = () => setHeld((current) => (current?.key === key ? undefined : current));
    return {
      key,
      problem: held && held.key === key ? held.problem : undefined,
      show: (problem) => (problem ? setHeld({ key, label, problem }) : clear()),
      refuse: (failure) => {
        const problem = failure instanceof ApiError ? failure.problem : UNREACHABLE;
        setHeld({ key, label, problem });
        const moved = stateMoved(problem);
        if (moved) (own ?? (() => reread(key)))();
        return moved;
      },
      clear,
    };
  }
  return { ...forKey(), held, forKey };
}

/** What {@link useRefusal} returns, for a component that hands the held refusal on to the records of a list. */
export type Refusals = ReturnType<typeof useRefusal>;
