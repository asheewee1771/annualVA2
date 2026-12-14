import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from "react";
import type { Held, Refusal } from "../hooks/useRefusal.ts";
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

/** Says that this control shows its own problem while `active` (it is on screen and would render one). */
export function useRefusalShown(refusal: Refusal, active = true): void {
  const { add, remove } = useContext(SlotsContext);
  const { key } = refusal;
  useEffect(() => {
    if (!active || key === undefined) return undefined;
    add(key);
    return () => remove(key);
  }, [active, key, add, remove]);
}

/**
 * A held refusal shown away from its record, for when the control that would show it is gone (a Finding that left the
 * list, a file that was replaced): what it was about, named as text, then the server's problem. Nothing for a refusal with
 * no record of its own, or one that a control inside the same {@link RefusalSlots} is showing.
 */
export function RefusalNotice({
  held,
  lead,
}: {
  held: Held | undefined;
  /** Before the label, such as "The review of"; leave it out when the label says it all. */
  lead?: string;
}) {
  const { shown } = useContext(SlotsContext);
  if (!held || held.key === undefined || shown.has(held.key)) return null;
  const words = [lead, held.label].filter((part) => part !== undefined).join(" ");
  return (
    <>
      {words === "" ? null : <p className="muted">{words}:</p>}
      <ErrorPanel problem={held.problem} />
    </>
  );
}
