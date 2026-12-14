import { useEffect, useRef, useState, type ChangeEvent, type FormEvent, type ReactNode } from "react";
import type { Problem } from "../../api/problem.ts";
import {
  deleteReportFile,
  EVIDENCE_UPLOAD_LIMITS,
  fetchReportFileContent,
  REPORT_UPLOAD_LIMITS,
  replaceReportFile,
  uploadReportFile,
  type FileKind,
  type PipelineStatus,
  type ReportFile,
} from "../../api/reportFiles.ts";
import type { ScanReportMode } from "../../api/scanReports.ts";
import { ClassifiedField } from "../../components/ClassifiedField.tsx";
import { ErrorPanel } from "../../components/ErrorPanel.tsx";
import { RefusalNotice, RefusalSlots, useRefusalShown } from "../../components/RefusalNotice.tsx";
import { useRefusal, type Held, type Refusal, type Refusals } from "../../hooks/useRefusal.ts";
import { saveFile } from "../shared/saveFile.ts";
import { ConfirmDelete } from "./ConfirmDelete.tsx";
import { Editable } from "./Editable.tsx";
import { ManualFindingEntry } from "./ManualFindingForm.tsx";
import { ScanDates, showsScanDate } from "./ScanDates.tsx";
import { ScanReportModeForm } from "./ScanReportModeForm.tsx";
import type { ScanReport } from "../shared/scanReports.ts";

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

function megabytes(bytes: number): string {
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

function refusal(title: string, detail: string): Problem {
  return { type: "about:blank", title, status: 400, detail };
}

function hasExtension(file: File, extensions: readonly string[]): boolean {
  return extensions.some((extension) => file.name.toLowerCase().endsWith(extension));
}

/** Early feedback for a supporting evidence file: a PDF or an HTML report, each with its own limit. */
function evidenceRefusalFor(file: File): Problem | undefined {
  const limit = EVIDENCE_UPLOAD_LIMITS.find((each) => hasExtension(file, each.extensions));
  // The browser reports no type for a file it cannot name, so an empty one is let through; one that is named must agree with
  // the extension (a page called .pdf, or a script called .html, is not sent). The server decides from the bytes either way.
  if (!limit || (file.type !== "" && file.type !== limit.mimeType))
    return refusal("A file is not an accepted type", "Attach a PDF or an HTML report (.pdf, .html or .htm).");
  if (file.size > limit.maxBytes) {
    return refusal("A file is too large", `A ${limit.label} file can be at most ${megabytes(limit.maxBytes)}.`);
  }
  return undefined;
}

/**
 * Early feedback only, so a file the server cannot accept is not sent: the server decides every file from its bytes and
 * stays the authority. Returns what to tell the person, or undefined when the file may be sent.
 */
function refusalFor(report: ScanReport, kind: FileKind, file: File): Problem | undefined {
  if (file.size === 0) return refusal("A file is empty", "Choose the report your tool exported.");
  if (kind === "EVIDENCE") return evidenceRefusalFor(file);
  const limits = REPORT_UPLOAD_LIMITS[report.type];
  if (file.size > limits.maxBytes) {
    return refusal(
      "A file is too large",
      `A ${report.title} file can be at most ${megabytes(limits.maxBytes)}.` +
        (report.tooLargeHint ? ` ${report.tooLargeHint}` : ""),
    );
  }
  if (!hasExtension(file, limits.extensions)) {
    return refusal("A file is not an accepted type", `Choose a ${limits.extensions.join(" or ")} file.`);
  }
  return undefined;
}

/**
 * Replace one report file with a rescan of it (story 39). The rescan is checked like any upload; the file and its findings
 * stay as they are until the rescan's findings are read, and a rescan that is rejected changes nothing. It is rendered
 * below the list of files, not inside its live region, and takes the focus when it opens.
 */
function ReplaceForm({
  submissionId,
  report,
  file,
  classification,
  onClose,
  onReplaced,
  refusal: held,
}: {
  submissionId: string;
  report: ScanReport;
  file: ReportFile;
  classification: string;
  onClose: () => void;
  onReplaced: () => void;
  refusal: Refusal;
}) {
  const [chosen, setChosen] = useState<File | undefined>(undefined);
  const [busy, setBusy] = useState(false);
  const input = useRef<HTMLInputElement>(null);
  const inputId = `replace-${file.id}`;
  const limits = REPORT_UPLOAD_LIMITS[report.type];

  useEffect(() => {
    input.current?.focus();
  }, [file.id]);

  function choose(event: ChangeEvent<HTMLInputElement>) {
    const next = event.target.files?.[0];
    const refused = next ? refusalFor(report, "MACHINE_READABLE", next) : undefined;
    held.show(refused);
    setChosen(refused ? undefined : next);
  }

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!chosen) return;
    setBusy(true);
    held.clear();
    let reread = false;
    try {
      await replaceReportFile(submissionId, file.id, chosen);
      onClose();
    } catch (failure) {
      reread = held.refuse(failure);
    } finally {
      setBusy(false);
      // A refusal that says the state moved has read the files again; any other outcome is read here.
      if (!reread) onReplaced();
    }
  }

  return (
    <form onSubmit={(event) => void submit(event)}>
      <p className="muted">
        The rescan is checked like any upload. Once its findings are read, the findings it still reports keep their
        status, new ones are added, and any it no longer reports in any file are proposed Remediated for the Cyber
        Manager to review. This file is kept, marked as replaced.
      </p>
      <ClassifiedField
        label={`Rescan of ${file.name} (${limits.extensions.join(", ")}, up to ${megabytes(limits.maxBytes)})`}
        classification={classification}
        id={inputId}
      >
        <input ref={input} id={inputId} type="file" accept={limits.extensions.join(",")} onChange={choose} />
      </ClassifiedField>
      <p>
        <button type="submit" className="button" disabled={!chosen || busy}>
          {busy ? "Uploading…" : "Replace"}
        </button>{" "}
        <button type="button" className="button button--secondary" onClick={onClose} disabled={busy}>
          Cancel
        </button>
      </p>
    </form>
  );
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
  refusal,
}: {
  submissionId: string;
  report: ScanReport;
  file: ReportFile;
  files: readonly ReportFile[];
  onReplace: (file: ReportFile) => void;
  /** The file was deleted: its row is about to go. */
  onDeleted: () => void;
  refusal: Refusal;
}) {
  const replaced = file.replacesId === null ? undefined : files.find((other) => other.id === file.replacesId);
  async function save() {
    refusal.clear();
    try {
      saveFile(await fetchReportFileContent(submissionId, file));
    } catch (failure) {
      refusal.refuse(failure);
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
        refusal={refusal}
      />
      {replaced ? <p className="muted">Rescan of {replaced.name}</p> : null}
      {file.message ? <p>{file.message}</p> : null}
      {file.status === "REJECTED_TOO_LARGE" && file.kind === "MACHINE_READABLE" && report.tooLargeHint ? (
        <p>{report.tooLargeHint}</p>
      ) : null}
    </li>
  );
}

/**
 * Choose files and upload them one after another; each is quarantined at once and checked afterwards. A file that fails
 * stops the rest, and the ones that were sent are not sent again when the person tries once more.
 */
function UploadForm({
  submissionId,
  report,
  kind,
  classification,
  onUploaded,
  refusal,
}: {
  submissionId: string;
  report: ScanReport;
  kind: FileKind;
  classification: string;
  onUploaded: () => void;
  refusal: Refusal;
}) {
  const [chosen, setChosen] = useState<File[]>([]);
  const [busy, setBusy] = useState(false);
  const form = useRef<HTMLFormElement>(null);
  const inputId = `files-${report.type}-${kind}`;
  const limits = REPORT_UPLOAD_LIMITS[report.type];
  const evidence = kind === "EVIDENCE";
  const label = evidence
    ? `Attach evidence (${EVIDENCE_UPLOAD_LIMITS.map((each) => `${each.label} up to ${megabytes(each.maxBytes)}`).join(", ")})`
    : `Add files (${limits.extensions.join(", ")}, up to ${megabytes(limits.maxBytes)} each)`;
  const accept = (
    evidence ? EVIDENCE_UPLOAD_LIMITS.flatMap((each) => [...each.extensions, each.mimeType]) : limits.extensions
  ).join(",");

  function choose(event: ChangeEvent<HTMLInputElement>) {
    const files = Array.from(event.target.files ?? []);
    const refused = files.map((file) => refusalFor(report, kind, file)).find((problem) => problem !== undefined);
    refusal.show(refused);
    setChosen(refused ? [] : files);
  }

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setBusy(true);
    refusal.clear();
    const remaining = [...chosen];
    let reread = false;
    try {
      for (let next = remaining[0]; next !== undefined; next = remaining[0]) {
        await uploadReportFile(submissionId, report.type, kind, next);
        remaining.shift();
      }
      form.current?.reset();
    } catch (failure) {
      reread = refusal.refuse(failure);
    } finally {
      setChosen(remaining);
      setBusy(false);
      // Some files may have been sent before the one that failed. A refusal that says the state moved has read the files
      // again; any other outcome is read here.
      if (!reread) onUploaded();
    }
  }

  return (
    <form ref={form} onSubmit={(event) => void submit(event)}>
      <ClassifiedField label={label} classification={classification} id={inputId}>
        <input id={inputId} type="file" multiple accept={accept} onChange={choose} />
      </ClassifiedField>
      {chosen.length > 0 ? (
        <p className="muted">
          {chosen.length} file{chosen.length === 1 ? "" : "s"} still to upload.
        </p>
      ) : null}
      <p>
        <button type="submit" className="button" disabled={chosen.length === 0 || busy}>
          {busy ? "Uploading…" : evidence ? "Attach" : "Upload"}
        </button>
      </p>
    </form>
  );
}

/** The files of one kind, each with its status, or a line saying there are none yet. */
function FileList({
  submissionId,
  report,
  evidence,
  files,
  onReplace,
  onDeleted,
  refusal,
}: {
  submissionId: string;
  report: ScanReport;
  evidence: boolean;
  files: readonly ReportFile[];
  onReplace: (file: ReportFile) => void;
  onDeleted: () => void;
  refusal: Refusal;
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
          refusal={refusal}
        />
      ))}
    </ul>
  );
}

/** What supporting evidence is, and the caution about HTML. */
function EvidenceNote() {
  return (
    <p className="muted">
      PDF or HTML reports for people to read. They are scanned for malware but never read for findings, and an HTML file
      is never shown here: it downloads as a file, so open it only if you trust it.
    </p>
  );
}

/** The upload form: supporting evidence goes in every mode while the VA Submission may be changed; report files only where the Scan Report takes them. */
function UploadSlot({
  evidence,
  uploadReportFiles,
  children,
}: {
  evidence: boolean;
  uploadReportFiles: boolean;
  children: ReactNode;
}) {
  if (evidence) return <Editable>{children}</Editable>;
  return uploadReportFiles ? children : null;
}

/** The key of the refusals of the actions on the files of one kind. */
function filesKey(kind: FileKind): string {
  return `files-${kind}`;
}

/** The held refusal, if its key passes `test`: each place shows the ones that are its own. */
function heldWhere(held: Held | undefined, test: (key: string) => boolean): Held | undefined {
  return held?.key !== undefined && test(held.key) ? held : undefined;
}

/**
 * The files of one kind, each with its status, and the control to add more; a problem shows beside the control. Below the
 * report files (outside their live region), the scan date and target of each one whose findings were read. Report files
 * are added only where the Scan Report's `allowed.uploadReportFiles` says so (`uploadReportFiles`); supporting evidence
 * goes in every mode, as long as the VA Submission may be changed ({@link Editable}).
 */
function FileSection({
  submissionId,
  report,
  kind,
  files,
  uploadReportFiles,
  classification,
  refusals,
  onChanged,
  onScanDateConfirmed,
  onConfirmRefused,
}: {
  submissionId: string;
  report: ScanReport;
  kind: FileKind;
  files: readonly ReportFile[];
  uploadReportFiles: boolean;
  classification: string;
  /** Held by the Scan Report's card, which stays mounted when a read again drops this section. */
  refusals: Refusals;
  onChanged: () => void;
  onScanDateConfirmed: () => void;
  onConfirmRefused: () => void;
}) {
  // Held by the card, not here: a read after a refusal can drop this section (tickets 75 and 76). A refused Confirm reads
  // the files and the VA Submission (not the Scan Reports, an audit entry each read); the others read the files and modes.
  const refusal = refusals.forKey(filesKey(kind), undefined, onChanged);
  useRefusalShown(refusal);
  const [replacingId, setReplacingId] = useState<string | undefined>(undefined);
  // When the Replace form closes (sent or cancelled), the focus goes back to the files, whose list it was opened from.
  const heading = useRef<HTMLHeadingElement>(null);
  // Read from the latest list, so a file that may no longer be replaced closes its form.
  const replacing = files.find((file) => file.id === replacingId && file.allowed.replace);
  const evidence = kind === "EVIDENCE";
  const uploadForm = (
    <UploadForm
      submissionId={submissionId}
      report={report}
      kind={kind}
      classification={classification}
      onUploaded={onChanged}
      refusal={refusal}
    />
  );
  return (
    <>
      <h4 ref={heading} tabIndex={-1}>
        {evidence ? "Supporting evidence" : "Report files"}
      </h4>
      {evidence ? <EvidenceNote /> : null}
      <FileList
        submissionId={submissionId}
        report={report}
        evidence={evidence}
        files={files}
        onReplace={(file) => setReplacingId(file.id)}
        onDeleted={() => {
          // A deleted file's row and its buttons go: the focus goes back to the files' heading. A refused deletion keeps
          // the row and the problem shows beside it; its Delete button takes the focus back while the file's
          // `allowed.delete` stays true (a refusal that says the state moved reads the files again, and a key that turned
          // false takes the button away).
          heading.current?.focus();
          onChanged();
        }}
        refusal={refusal}
      />
      {replacing ? (
        <ReplaceForm
          key={replacing.id}
          submissionId={submissionId}
          report={report}
          file={replacing}
          classification={classification}
          onClose={() => {
            setReplacingId(undefined);
            heading.current?.focus();
          }}
          onReplaced={onChanged}
          refusal={refusal}
        />
      ) : null}
      {refusal.problem ? <ErrorPanel problem={refusal.problem} /> : null}
      <ScanDates
        submissionId={submissionId}
        files={files.filter(showsScanDate)}
        classification={classification}
        refusalFor={(file) => refusals.forKey(file.id, file.name, onConfirmRefused)}
        onConfirmed={onScanDateConfirmed}
      />
      <RefusalNotice
        held={heldWhere(refusals.held, (key) => files.some((file) => file.id === key))}
        lead="The scan date and target of"
      />
      <UploadSlot evidence={evidence} uploadReportFiles={uploadReportFiles}>
        {uploadForm}
      </UploadSlot>
    </>
  );
}

/**
 * One Scan Report (stories 20, 22, 23, 24, 25, 27 and 39): how it is provided, then its machine-readable files, the form
 * to enter a Finding by hand when its tool cannot export one, and, in every mode, its supporting evidence. Each control
 * is offered where the Scan Report's Allowed Actions say so: the report files' upload (`uploadReportFiles`), the Finding's
 * form (`enterFindings`) and the choice of mode (`changeMode`, in the form). Each file shows its pipeline status and, for a
 * rejected one, the plain message the server gave; a report file is replaced with a rescan, deleted, downloaded, and its
 * scan date and target confirmed or corrected, where its own Allowed Actions say so (ADR 0062).
 * Several files make one Scan Report. Evidence is never shown in the page: it is only offered as a download.
 */
export function ScanReportCard({
  submissionId,
  report,
  mode,
  files,
  classification,
  onChanged,
  onModeChanged,
  onFindingEntered,
  onScanDateConfirmed,
  onConfirmRefused,
}: {
  submissionId: string;
  report: ScanReport;
  /** How it is provided; undefined until the server has said. */
  mode: ScanReportMode | undefined;
  files: readonly ReportFile[];
  classification: string;
  onChanged: () => void;
  onModeChanged: () => void;
  onFindingEntered: () => void;
  /** A scan date and target were confirmed: the age of the files is asked for again. */
  onScanDateConfirmed: () => void;
  /** A scan date and target were refused: the files and the VA Submission, whose answer their keys include, are read again. */
  onConfirmRefused: () => void;
}) {
  // The report files are listed while there are some or the Scan Report takes them; the evidence section is always there.
  const uploadReportFiles = mode?.allowed.uploadReportFiles ?? false;
  // Every refusal of the card is held here, which stays mounted when a read takes a form or a section away or remakes it.
  const refusals = useRefusal(onModeChanged);
  const kinds: readonly FileKind[] =
    uploadReportFiles || files.some((file) => file.kind === "MACHINE_READABLE")
      ? ["MACHINE_READABLE", "EVIDENCE"]
      : ["EVIDENCE"];
  return (
    <section className="card" aria-labelledby={`report-${report.type}`}>
      <RefusalSlots>
        <h3 id={`report-${report.type}`}>{report.title}</h3>
        <p className="muted">{report.note}</p>
        {mode ? (
          <Editable>
            <ScanReportModeForm
              key={`${mode.mode}|${mode.justification ?? ""}|${mode.allowedModes.join(",")}|${mode.allowed.changeMode}`}
              submissionId={submissionId}
              report={report}
              current={mode}
              classification={classification}
              onChanged={onModeChanged}
              refusal={refusals.forKey("mode")}
            />
          </Editable>
        ) : null}
        <ManualFindingEntry
          enterFindings={mode?.allowed.enterFindings ?? false}
          submissionId={submissionId}
          report={report}
          classification={classification}
          onEntered={onFindingEntered}
          refusal={refusals.forKey("manual")}
        />
        {kinds.map((kind) => (
          <FileSection
            key={kind}
            submissionId={submissionId}
            report={report}
            kind={kind}
            files={files.filter((file) => file.kind === kind)}
            uploadReportFiles={uploadReportFiles}
            classification={classification}
            onChanged={onChanged}
            onScanDateConfirmed={onScanDateConfirmed}
            refusals={refusals}
            onConfirmRefused={onConfirmRefused}
          />
        ))}
        <RefusalNotice held={heldWhere(refusals.held, (key) => key.startsWith("files-"))} />
      </RefusalSlots>
    </section>
  );
}
