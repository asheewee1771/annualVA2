package sg.annualva.submission;

import java.util.UUID;

/**
 * Whether a file can stand as evidence: an Exemption's evidence file (ticket 40) or a Risk Accepted proposal's approval
 * memo (ticket 19). It is a supporting evidence file of the same VA Submission that passed every stage of the upload
 * pipeline (READY, ADR 0026). The files are kept by the module above this one, which implements it with the one rule a
 * file's {@code allowed.useAsEvidence} reads too (ADR 0062 item 2), so the Exemption request and the proposal ask it
 * under their lock without reaching up.
 */
public interface EvidenceFiles {

    /** True for a READY supporting evidence file of this VA Submission. Must run in the caller's transaction. */
    boolean isReadyEvidence(UUID submissionId, UUID fileId);
}
