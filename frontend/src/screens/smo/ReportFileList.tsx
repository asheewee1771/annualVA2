import {
  deleteReportFile,
  fetchReportFileContent,
  type PipelineStatus,
  type ReportFile,
} from "../../api/reportFiles.ts";
import { ErrorPanel } from "../../components/ErrorPanel.tsx";
import { useRefusalShown } from "../../components/RefusalNotice.tsx";
import type { Refusal } from "../../hooks/useRefusal.ts";
import type { ScanReport } from "../shared/scanReports.ts";
import { saveFile } from "../shared/saveFile.ts";
import { ConfirmDelete } from "./ConfirmDelete.tsx";

/** The held refusal of one action on one file; the card holds them, the row shows them. */
export type RefusalFor = (file: ReportFile, action: "download" | "delete" | "replace") => Refusal;

/** What a file's status means to the person, in the order the stages run. */
const STATUS_LABELS: Readonly<Record<PipelineStatus, string>> = {
  QUARANTINED: "Received, waiting for the malware scan",
  SCAN_SUBMITTED: "Being scanned for malware",
  SCAN_CLEAN: "Scanned clean, checking the file",
  TYPE_OK: "Type accepted, checking the structure",
  SCHEMA_OK: "Accepted",
  PARSED: "Accepted, findings read",
  READY: "Accepted as supporting evidence",
  REJECTED_MALWARE: "Rejected",
  REJECTED_SANITIZED: "Rejected: modified during scanning",
  REJECTED_SCAN_TIMEOUT: "Rejected",
  REJECTED_TYPE: "Rejected",
  REJECTED_TOO_LARGE: "Rejected",
  REJECTED_TOO_MANY_FINDINGS: "Rejected: too many findings",
  REJECTED_UNREADABLE: "Rejected",
  REJECTED_SCHEMA: "Rejected",
  REJECTED_HASH_MISMATCH: "Rejected",
  REJECTED_ENCRYPTED: "Rejected: password protected",
  REJECTED_FUTURE_DATED: "Rejected: dated in the future",
};

function isRejected(file: ReportFile): boolean {
  return file.status.startsWith("REJECTED_");
}

export function megabytes(bytes: number): string {
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

/** A replaced file says so, and says when its content has been disposed of (its record is kept, ticket 49). */
function ReplacedFlags({ file }: { file: ReportFile }) {
  if (file.supersededBy === null) return null;
  return (
    <>
      {" "}
      <span className="flag">
        {file.supersededByLiveRescan ? "Replaced by a rescan" : "Replaced by a rescan that was deleted"}
      </span>
      {file.contentDisposedAt === null ? null : (
        <>
          {" "}
          <span className="flag">Content disposed of</span>
        </>
      )}
    </>
  );
}

/**
 * The controls that change a file, each offered only when the server's Allowed Action for it is true (ADR 0062): Replace
 * with a rescan (`allowed.replace`) and Delete for one uploaded by mistake (`allowed.delete`, ticket 60); nothing when
 * neither is. The keys include the VA Submission's own answer, so none is offered once it is submitted. The command
 * still decides, and a refusal shows the server's problem.
 */
function FileChanges({
  submissionId,
  file,
  onReplace,
  onDeleted,
  refusal,
}: {
  submissionId: string;
  file: ReportFile;
  onReplace: (file: ReportFile) => void;
  onDeleted: () => void;
  /** The held refusal of this file's Delete, shown by the row. */
  refusal: Refusal;
}) {
  if (!file.allowed.replace && !file.allowed.delete) return null;

  async function remove(): Promise<boolean> {
    refusal.clear();
    try {
      await deleteReportFile(submissionId, file.id);
    } catch (failure) {
      refusal.refuse(failure);
      return false;
    }
    onDeleted();
    return true;
  }

  return (
    <>
      {" "}
      {file.allowed.replace ? (
        <button type="button" className="button button--secondary" onClick={() => onReplace(file)}>
          Replace<span className="visually-hidden"> {file.name}</span>
        </button>
      ) : null}
      {file.allowed.delete ? (
        <ConfirmDelete
          name={file.name}
          what="file"
          consequence="Delete this file? A Finding no other file reports is removed if it never had a status; one that had a status stays and is proposed Remediated."
          onDelete={remove}
        />
      ) : null}
    </>
  );
}

/**
 * One file with its pipeline status and, when it was rejected, the server's plain message; a rescan names the file it
 * replaces and a replaced file says so. Download, Replace and Delete are offered from the file's Allowed Actions.
 */
function FileRow({
  submissionId,
  report,
  file,
  files,
  onReplace,
  onDeleted,
  refusalFor,
}: {
  submissionId: string;
  report: ScanReport;
  file: ReportFile;
  files: readonly ReportFile[];
  onReplace: (file: ReportFile) => void;
  /** The file was deleted: its row is about to go. */
  onDeleted: () => void;
  refusalFor: RefusalFor;
}) {
  // Each action's refusal is held by the card, per file, and shown here, where the button was.
  const download = refusalFor(file, "download");
  const deletion = refusalFor(file, "delete");
  useRefusalShown(download);
  useRefusalShown(deletion);
  const replaced = file.replacesId === null ? undefined : files.find((other) => other.id === file.replacesId);
  async function save() {
    download.clear();
    try {
      saveFile(await fetchReportFileContent(submissionId, file));
    } catch (failure) {
      download.refuse(failure);
    }
  }

  return (
    <li>
      <strong>{file.name}</strong> <span className="muted">({megabytes(file.sizeBytes)})</span>{" "}
      <span className={isRejected(file) ? "flag flag--danger" : "flag"}>{STATUS_LABELS[file.status]}</span>
      <ReplacedFlags file={file} />
      {file.allowed.download ? (
        <>
          {" "}
          <button type="button" className="button button--secondary" onClick={() => void save()}>
            Download<span className="visually-hidden"> {file.name}</span>
          </button>
        </>
      ) : null}
      <FileChanges
        submissionId={submissionId}
        file={file}
        onReplace={onReplace}
        onDeleted={onDeleted}
        refusal={deletion}
      />
      {download.problem ? <ErrorPanel problem={download.problem} /> : null}
      {deletion.problem ? <ErrorPanel problem={deletion.problem} /> : null}
      {replaced ? <p className="muted">Rescan of {replaced.name}</p> : null}
      {file.message ? <p>{file.message}</p> : null}
      {file.status === "REJECTED_TOO_LARGE" && file.kind === "MACHINE_READABLE" && report.tooLargeHint ? (
        <p>{report.tooLargeHint}</p>
      ) : null}
    </li>
  );
}

/** The files of one kind, each with its status, or a line saying there are none yet. */
export function FileList({
  submissionId,
  report,
  evidence,
  files,
  onReplace,
  onDeleted,
  refusalFor,
}: {
  submissionId: string;
  report: ScanReport;
  evidence: boolean;
  files: readonly ReportFile[];
  onReplace: (file: ReportFile) => void;
  onDeleted: () => void;
  refusalFor: RefusalFor;
}) {
  if (files.length === 0) {
    return <p>{evidence ? "No supporting evidence attached yet." : "No files uploaded yet."}</p>;
  }
  return (
    <ul className="plain-list" aria-live="polite">
      {files.map((file) => (
        <FileRow
          key={file.id}
          submissionId={submissionId}
          report={report}
          file={file}
          files={files}
          onReplace={onReplace}
          onDeleted={onDeleted}
          refusalFor={refusalFor}
        />
      ))}
    </ul>
  );
}
