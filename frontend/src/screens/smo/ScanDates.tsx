import type { ReportFile } from "../../api/reportFiles.ts";
import type { Refusal } from "../../hooks/useRefusal.ts";
import { ScanDateForm } from "./ScanDateForm.tsx";

/**
 * A file whose scan date and target the section shows: its findings were read and no rescan has replaced it. This only
 * chooses what is displayed, from the status label and the fact {@link ReplacedFlags} shows; it offers nothing.
 */
export function showsScanDate(file: ReportFile): boolean {
  return file.status === "PARSED" && file.supersededBy === null;
}

/**
 * The scan date and target of each report file the section shows. Whether one can be confirmed or corrected is the
 * server's `allowed.confirm` (ADR 0062), read by each {@link ScanDateForm}: once the VA Submission is submitted a file
 * shows what was confirmed and no form.
 */
export function ScanDates({
  submissionId,
  files,
  classification,
  refusalFor,
  onConfirmed,
}: {
  submissionId: string;
  files: readonly ReportFile[];
  classification: string;
  /** The held refusal of one file: its problem marks only that file's inputs. */
  refusalFor: (file: ReportFile) => Refusal;
  onConfirmed: () => void;
}) {
  if (files.length === 0) return null;
  // The sentence asks for a confirmation only while the server offers one (`allowed.confirm`).
  const confirmable = files.some((file) => file.allowed.confirm);
  return (
    <>
      <h4>Scan dates and targets</h4>
      <p className="muted">
        {confirmable
          ? "Confirm when each scan was made and what it scanned, or correct what the file says. A file more than 90 days old cannot be submitted, and a changed target is marked for the Cyber Manager."
          : "When each scan was made and what it scanned, as the file says and as it was confirmed."}
      </p>
      {files.map((file) => (
        <ScanDateForm
          key={file.id}
          submissionId={submissionId}
          file={file}
          classification={classification}
          refusal={refusalFor(file)}
          onConfirmed={onConfirmed}
        />
      ))}
    </>
  );
}
