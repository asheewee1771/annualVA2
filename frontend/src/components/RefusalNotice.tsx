import { createContext, useCallback, useContext, useLayoutEffect, useMemo, useState, type ReactNode } from "react";
import type { Refusal, Refusals } from "../hooks/useRefusal.ts";
import { ErrorPanel } from "./ErrorPanel.tsx";

interface Slots {
  shown: ReadonlySet<string>;
  add: (key: string) => void;
  remove: (key: string) => void;
}

const NONE: Slots = { shown: new Set(), add: () => undefined, remove: () => undefined };
const SlotsContext = createContext<Slots>(NONE);

/**
 * Wraps a list whose controls show their own refusal: every control that does so says it with {@link useRefusalShown},
 * and the {@link RefusalNotice} inside shows only what no control is showing. The two cannot drift apart, since the
 * controls report themselves.
 */
export function RefusalSlots({ children }: { children: ReactNode }) {
  const [shown, setShown] = useState<ReadonlySet<string>>(new Set());
  const add = useCallback((key: string) => setShown((current) => new Set(current).add(key)), []);
  const remove = useCallback(
    (key: string) =>
      setShown((current) => {
        const next = new Set(current);
        next.delete(key);
        return next;
      }),
    [],
  );
  const slots = useMemo(() => ({ shown, add, remove }), [shown, add, remove]);
  return <SlotsContext.Provider value={slots}>{children}</SlotsContext.Provider>;
}

/**
 * Says that this control shows its own problem: it is on screen (`active`) and holds one. Only a control with a problem
 * registers, so a page of rows costs nothing until one is refused, and the registry holds at most the one held key. It is
 * a layout effect, so the notice and the control are never on screen together, or both missing, in a painted frame.
 */
export function useRefusalShown(refusal: Refusal, active = true): void {
  const { add, remove } = useContext(SlotsContext);
  const key = active && refusal.problem ? refusal.key : undefined;
  useLayoutEffect(() => {
    if (key === undefined) return undefined;
    add(key);
    return () => remove(key);
  }, [key, add, remove]);
}

/**
 * The one catch-all for a held refusal: it shows whatever is held that no control inside the same {@link RefusalSlots} is
 * showing (the control or its whole row, section or form is gone), with what it was about as text, then the server's
 * problem, and a Dismiss since nothing else will clear a problem about a record that left. Nothing for a refusal with no
 * record of its own, which its holder shows itself.
 */
export function RefusalNotice({ refusals, lead }: { refusals: Refusals; lead?: string }) {
  const { shown } = useContext(SlotsContext);
  const { held } = refusals;
  if (!held || held.key === undefined || shown.has(held.key)) return null;
  const words = [lead, held.label].filter((part) => part !== undefined).join(" ");
  return (
    <>
      {words === "" ? null : <p className="muted">{words}:</p>}
      <ErrorPanel problem={held.problem} />
      <p>
        <button type="button" className="button button--secondary" onClick={refusals.dismiss}>
          Dismiss<span className="visually-hidden"> this problem</span>
        </button>
      </p>
    </>
  );
}
