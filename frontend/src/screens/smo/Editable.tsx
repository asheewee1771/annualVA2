import { createContext, useContext, type ReactNode } from "react";

/**
 * Whether the SMO/Tech Lead may change the VA Submission on screen. The prepare screen decides it once, from the
 * server's `allowed.edit` (ADR 0062); the controls that change the VA Submission read it through {@link Editable}. A
 * report file's own controls (Replace, Delete, its scan-date form) are offered from that file's `allowed` instead,
 * which includes this answer.
 */
export const EditableContext = createContext(true);

/**
 * Holds controls that change the VA Submission. While it may not be changed (once it is submitted, say) they are shown
 * disabled (a disabled fieldset), so read-only is decided in one place for them; they then read as unavailable, not
 * busy (`.editable:disabled`, ticket 65). Downloads and the controls that only change what is shown sit outside, and so
 * do a report file's own controls, which are hidden, not disabled, when their Allowed Action is false. The server
 * refuses every change after submit in any case.
 */
export function Editable({ children }: { children: ReactNode }) {
  const editable = useContext(EditableContext);
  return (
    <fieldset className="plain-fieldset editable" disabled={!editable}>
      {children}
    </fieldset>
  );
}
