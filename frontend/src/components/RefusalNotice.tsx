import type { Held } from "../hooks/useRefusal.ts";
import { ErrorPanel } from "./ErrorPanel.tsx";

/**
 * A held refusal shown away from its record, for when the record is no longer where its control was (a Finding that left
 * the list, a file that was replaced): what it was about, named as text, then the server's problem. `shownFor` lists the
 * keys whose controls show their own problem on screen now; a refusal for one of those is not shown twice. Nothing is
 * shown for a refusal with no record of its own.
 */
export function RefusalNotice({
  held,
  lead,
  shownFor,
}: {
  held: Held | undefined;
  /** Before the label, such as "The review of"; leave it out when the label says it all. */
  lead?: string;
  shownFor: readonly string[];
}) {
  if (!held || held.key === undefined || shownFor.includes(held.key)) return null;
  const words = [lead, held.label].filter((part) => part !== undefined).join(" ");
  return (
    <>
      {words === "" ? null : <p className="muted">{words}:</p>}
      <ErrorPanel problem={held.problem} />
    </>
  );
}
