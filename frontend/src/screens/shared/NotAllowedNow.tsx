/** What a screen's controls would do, as the verb phrase the notice reads. */
type Action = "review" | "endorse or return" | "change" | "submit" | "resubmit";

/**
 * The notice a screen shows where its controls would be, in the state they act in, when the server's Allowed Action for
 * them is false (ADR 0062): the same sentence and markup on each screen that shows one. It gives no reason, as the
 * server states none for a false key; the screen's state and flags say the rest, and the command still decides.
 */
export function NotAllowedNow({ action }: { action: Action }) {
  return (
    <div className="notice" role="status">
      <p>You cannot {action} it now.</p>
    </div>
  );
}
