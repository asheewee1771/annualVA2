import { useEffect, useRef } from "react";
import type { ReportFile } from "../../api/reportFiles.ts";
import type { ScanReportMode } from "../../api/scanReports.ts";
import { ErrorPanel } from "../../components/ErrorPanel.tsx";
import { usePolling } from "../../hooks/usePolling.ts";
import type { Resource } from "../../hooks/useResource.ts";
import { ScanReportCard } from "./ScanReportCard.tsx";
import { inProgress, SCAN_REPORTS } from "../shared/scanReports.ts";

/**
 * The three Scan Report cards of a VA Submission with how each is provided and their files. A file moves through the
 * malware scan and the checks on the server, so the list is asked for again until none is still on its way (and not while
 * the tab is hidden). The list is the screen's, shared with the Findings, whose approval memos are among its files; so are
 * the word that a Finding was entered by hand, after which the Findings are asked for again, and the word that a scan date
 * was confirmed, after which the readiness is. What a Scan Report holds decides its `allowed.changeMode`, so the modes are
 * asked for again after a change to the files and once the checks of a file have ended (a rejected file holds nothing).
 */
export function ScanReportsSection({
  submissionId,
  files,
  modes,
  classification,
  onFindingEntered,
  onScanDateConfirmed,
  reloadSubmission,
}: {
  submissionId: string;
  files: Resource<ReportFile[]>;
  modes: Resource<ScanReportMode[]>;
  classification: string;
  onFindingEntered: () => void;
  onScanDateConfirmed: () => void;
  /** Reads the VA Submission again: after a refused Confirm, whose key includes its answer. */
  reloadSubmission: () => void;
}) {
  // Only this submission's files: a screen that was showing another submission never shows its files for a moment.
  const ofThisSubmission = (files.data ?? []).filter((file) => file.submissionId === submissionId);
  const waiting = ofThisSubmission.some(inProgress);
  const { slow } = usePolling(waiting, files.loading, files.reload);
  const reloadFiles = files.reload;
  const reloadModes = modes.reload;
  const changed = () => {
    reloadFiles();
    reloadModes();
  };
  // A refused Confirm reads the files and the VA Submission, not the Scan Reports (every read of them is an audit entry): if
  // the VA Submission's `allowed.edit` changed, the screen reads the files, the modes and the Findings once for it.
  const confirmRefused = () => {
    reloadFiles();
    reloadSubmission();
  };
  const wasWaiting = useRef(false);
  useEffect(() => {
    if (wasWaiting.current && !waiting) reloadModes();
    wasWaiting.current = waiting;
  }, [waiting, reloadModes]);

  return (
    <>
      {files.error ? <ErrorPanel problem={files.error.problem} /> : null}
      {modes.error ? <ErrorPanel problem={modes.error.problem} /> : null}
      {waiting && slow ? (
        <p className="notice" role="status">
          The checks are taking longer than usual. You can leave this page and come back; the files keep being checked.
        </p>
      ) : null}
      {SCAN_REPORTS.map((report) => (
        <ScanReportCard
          key={report.type}
          submissionId={submissionId}
          report={report}
          mode={modes.data?.find((each) => each.reportType === report.type)}
          files={ofThisSubmission.filter((file) => file.reportType === report.type)}
          classification={classification}
          onChanged={changed}
          onModeChanged={modes.reload}
          onFindingEntered={onFindingEntered}
          onScanDateConfirmed={onScanDateConfirmed}
          onConfirmRefused={confirmRefused}
        />
      ))}
    </>
  );
}
