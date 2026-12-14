import type { Held } from "../hooks/useRefusal.ts";
import { ErrorPanel } from "./ErrorPanel.tsx";

/**
 * A held refusal shown away from its record, for when the record is no longer where its control was (a Finding that left
 * the list, a file that was replaced): what it was about, named as text, then the server's problem. Nothing when no
 * refusal is held for a record that is gone, so a refusal still shown beside its control is not shown twice.
 */
export function RefusalNotice({ held, lead, shown }: { held: Held | undefined; lead: string; shown: boolean }) {
  if (!held || held.key === undefined || shown) return null;
  return (
    <>
      <p className="muted">{held.label === undefined ? `${lead}:` : `${lead} ${held.label}:`}</p>
      <ErrorPanel problem={held.problem} />
    </>
  );
}
