package sg.annualva.finding;

import java.util.Arrays;
import java.util.List;

/**
 * How a Scan Report of a VA Submission is provided (story 23, ADR 0030). Secure Configuration is always required, so it is
 * uploaded or entered by hand and never not applicable.
 */
public enum ReportMode {
    /** The tool's machine-readable report is uploaded and read for Findings: every Scan Report until its mode is set. */
    UPLOAD,
    /**
     * The Scan Report does not apply to the System (Dependency-Check or Burp Suite only), with a justification the Cyber
     * Manager reviews like a Finding.
     */
    NOT_APPLICABLE,
    /**
     * The tool cannot export a machine-readable report, with a justification: the SMO/Tech Lead types its Findings in, and
     * each is marked Manually Entered.
     */
    MANUAL;

    /**
     * Whether a Scan Report in this mode takes report files: only an uploaded one. The upload ({@link
     * ScanReports#takesReportFiles}) refuses {@code wrong-report-mode} by it and a Scan Report's
     * {@code allowed.uploadReportFiles} reads it (ADR 0062 item 2).
     */
    boolean takesReportFiles() {
        return this == UPLOAD;
    }

    /**
     * Whether a Scan Report in this mode takes Findings typed in: only one marked for it. {@link ManualFindings#enter}
     * refuses {@code wrong-report-mode} by it and {@code allowed.enterFindings} reads it.
     */
    boolean takesFindingsByHand() {
        return this == MANUAL;
    }

    /**
     * Whether a Scan Report in this mode has a justification for the Cyber Manager to review: only a not-applicable one.
     * {@link Reviews#reviewReport} refuses {@code not-reviewable} by it and {@code allowed.reviewJustification} reads it.
     */
    boolean hasJustificationToReview() {
        return this == NOT_APPLICABLE;
    }

    /**
     * The modes a Scan Report of this type may be set to: every mode, but Secure Configuration is always required, so
     * never not applicable. {@link ScanReports#setMode} refuses a mode outside it with 400 {@code invalid-field}, and a
     * Scan Report's {@code allowedModes} is this list (ADR 0062 item 5).
     */
    static List<ReportMode> allowedFor(ReportType type) {
        return Arrays.stream(values()).filter(mode -> mode != NOT_APPLICABLE || type != ReportType.SECURE_CONFIGURATION)
                .toList();
    }
}
