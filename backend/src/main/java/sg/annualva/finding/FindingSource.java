package sg.annualva.finding;

/** Where a Finding came from (story 23). */
public enum FindingSource {
    /** Read from a Scan Report file by its parser. */
    PARSED,
    /**
     * Typed in by the SMO/Tech Lead because the tool cannot export a machine-readable report: always shown as Manually
     * Entered, for the Cyber Manager to check more closely (story 52).
     */
    MANUAL;

    /**
     * Whether the SMO/Tech Lead may delete a Finding of this source (ticket 60): only one they entered by hand. A parsed
     * Finding goes only with the file that reports it. The command ({@link ManualFindings#delete}) refuses by it and a
     * Finding's {@code allowed.delete} reads it (ADR 0062 item 2).
     */
    boolean deletableByHand() {
        return this == MANUAL;
    }
}
