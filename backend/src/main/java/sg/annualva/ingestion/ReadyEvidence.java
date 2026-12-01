package sg.annualva.ingestion;

import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import sg.annualva.submission.EvidenceFiles;

/**
 * A file named as evidence, an Exemption's (ticket 40) or a Risk Accepted approval memo (ticket 19), is a supporting
 * evidence file of the same VA Submission that has passed every stage of the pipeline (READY, ADR 0026): it came in
 * through the one upload path, was scanned and type-checked, and is served only as an attachment, like every file. The
 * rule is {@link ReportFileStore.Row#readyEvidence}, which a file's {@code allowed.useAsEvidence} reads too (ADR 0062
 * item 2).
 */
@Component
class ReadyEvidence implements EvidenceFiles {

    private final ReportFileStore store;

    ReadyEvidence(ReportFileStore store) {
        this.store = store;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean isReadyEvidence(UUID submissionId, UUID fileId) {
        return store.find(fileId).filter(file -> file.submissionId().equals(submissionId))
                .filter(ReportFileStore.Row::readyEvidence).isPresent();
    }
}
