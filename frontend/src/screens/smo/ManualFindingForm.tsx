import { useState, type FormEvent } from "react";
import { enterManualFinding, MANUAL_LIMITS, type Severity } from "../../api/findings.ts";
import { ClassifiedField } from "../../components/ClassifiedField.tsx";
import { ErrorPanel } from "../../components/ErrorPanel.tsx";
import { useRefusalShown } from "../../components/RefusalNotice.tsx";
import type { Refusal } from "../../hooks/useRefusal.ts";
import { SEVERITY_LABELS } from "../shared/findingStatuses.ts";
import type { ScanReport } from "../shared/scanReports.ts";

const SEVERITIES: readonly Severity[] = ["CRITICAL", "HIGH", "MEDIUM", "LOW", "INFORMATIONAL"];

type TextField = keyof typeof MANUAL_LIMITS;

const TEXT_FIELDS: readonly { name: TextField; label: string }[] = [
  { name: "title", label: "Title" },
  { name: "identifier", label: "Identifier (CVE, rule or issue id)" },
  { name: "packageOrRule", label: "Package, rule, or host and path" },
];

const EMPTY: Readonly<Record<TextField, string>> = { title: "", identifier: "", packageOrRule: "" };

/**
 * Type in one Finding of a Scan Report whose tool cannot export a machine-readable report (story 23): its title,
 * identifier, package or rule and severity, each input with its classification label (IM8 dp-8) and the server's length
 * limit. The Finding joins the list below, marked Manually Entered, and needs a status like any other. A refusal is held by
 * the caller ({@link ManualFindingEntry} for the Scan Report's card), which stays mounted when the form goes.
 */
function ManualFindingForm({
  submissionId,
  report,
  classification,
  onEntered,
  refusal,
}: {
  submissionId: string;
  report: ScanReport;
  classification: string;
  onEntered: () => void;
  refusal: Refusal;
}) {
  const [values, setValues] = useState<Record<TextField, string>>(EMPTY);
  const [severity, setSeverity] = useState<Severity>("HIGH");
  const [busy, setBusy] = useState(false);
  const { problem, clear, refuse } = refusal;
  const idOf = (name: string): string => `manual-${report.type}-${name}`;

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setBusy(true);
    clear();
    try {
      await enterManualFinding(submissionId, { reportType: report.type, ...values, severity });
      setValues(EMPTY);
      onEntered();
    } catch (failure) {
      refuse(failure);
    } finally {
      setBusy(false);
    }
  }

  return (
    <form onSubmit={(event) => void submit(event)}>
      <h4>Enter a Finding by hand</h4>
      <p className="muted">Each Finding you enter is marked Manually Entered for the Cyber Manager to check closely.</p>
      {TEXT_FIELDS.map((field) => (
        <ClassifiedField key={field.name} label={field.label} classification={classification} id={idOf(field.name)}>
          <input
            id={idOf(field.name)}
            type="text"
            required
            maxLength={MANUAL_LIMITS[field.name]}
            value={values[field.name]}
            aria-invalid={problem?.field === field.name}
            onChange={(event) => setValues((current) => ({ ...current, [field.name]: event.target.value }))}
          />
        </ClassifiedField>
      ))}
      <ClassifiedField label="Severity" classification={classification} id={idOf("severity")}>
        <select
          id={idOf("severity")}
          value={severity}
          aria-invalid={problem?.field === "severity"}
          onChange={(event) => setSeverity(event.target.value as Severity)}
        >
          {SEVERITIES.map((each) => (
            <option key={each} value={each}>
              {SEVERITY_LABELS[each]}
            </option>
          ))}
        </select>
      </ClassifiedField>
      {problem ? <ErrorPanel problem={problem} /> : null}
      <p>
        <button type="submit" className="button" disabled={busy}>
          {busy ? "Adding…" : "Add Finding"}
          <span className="visually-hidden"> to {report.title}</span>
        </button>
      </p>
    </form>
  );
}

/**
 * The form to enter a Finding by hand while the Scan Report's `allowed.enterFindings` is true (ADR 0062). A refused entry
 * reads the Scan Reports again (the key lives there), which can turn the key false and take the form away, so the refusal
 * is held by the caller and its problem is shown here, where the form was.
 */
export function ManualFindingEntry({
  enterFindings,
  refusal,
  ...form
}: {
  enterFindings: boolean;
  submissionId: string;
  report: ScanReport;
  classification: string;
  onEntered: () => void;
  refusal: Refusal;
}) {
  useRefusalShown(refusal);
  if (enterFindings) return <ManualFindingForm {...form} refusal={refusal} />;
  return refusal.problem ? <ErrorPanel problem={refusal.problem} /> : null;
}
