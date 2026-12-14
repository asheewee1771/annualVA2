import { useState, type FormEvent } from "react";
import {
  deleteManualFinding,
  proposeStatus,
  type Finding,
  type FindingStatus,
  type ReplacedFile,
} from "../../api/findings.ts";
import { fetchReportFileContent, type ReportFile } from "../../api/reportFiles.ts";
import { ErrorPanel } from "../../components/ErrorPanel.tsx";
import { useRefusal, type Refusal } from "../../hooks/useRefusal.ts";
import {
  inputFor,
  proposalDetail,
  REVIEW_LABELS,
  SEVERITY_LABELS,
  severityClass,
  statusSpec,
  STATUSES,
  type FieldName,
} from "../shared/findingStatuses.ts";
import { ProposedAsMark } from "../shared/FindingCells.tsx";
import { saveFile } from "../shared/saveFile.ts";
import { ConfirmDelete } from "./ConfirmDelete.tsx";
import { Editable } from "./Editable.tsx";
import { ProposalFieldInput } from "./ProposalFieldInput.tsx";
import { reportTitle } from "../shared/scanReports.ts";

type Values = Partial<Record<FieldName, string>>;

/** What the SMO/Tech Lead fills in to propose a status: the fields it requires, and the button that sends them. */
function ProposalForm({
  finding,
  status,
  memos,
  classification,
  onProposed,
  onRefused,
}: {
  finding: Finding;
  status: FindingStatus;
  memos: readonly ReportFile[];
  classification: string;
  onProposed: () => void;
  /** Reads the list again after a refusal that says the state moved on. */
  onRefused: () => void;
}) {
  const spec = statusSpec(status);
  const [values, setValues] = useState<Values>({});
  const [busy, setBusy] = useState(false);
  // Kept here: the form is not taken away by a key (it is disabled by `Editable`), and a new choice of status is a new form.
  const { problem, clear, refuse } = useRefusal(onRefused);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setBusy(true);
    clear();
    try {
      await proposeStatus(finding.id, inputFor(spec, values));
      onProposed();
    } catch (failure) {
      refuse(failure);
    } finally {
      setBusy(false);
    }
  }

  return (
    <form onSubmit={(event) => void submit(event)}>
      {spec.fields.map((field) => (
        <ProposalFieldInput
          key={field.name}
          idPrefix={finding.id}
          spec={field}
          value={values[field.name] ?? ""}
          invalid={problem?.field === field.name}
          memos={memos}
          classification={classification}
          onChange={(name, value) => setValues((current) => ({ ...current, [name]: value }))}
        />
      ))}
      {problem ? <ErrorPanel problem={problem} /> : null}
      <p>
        <button type="submit" className="button" disabled={busy}>
          {busy ? "Saving…" : `Propose ${spec.label}`}
          <span className="visually-hidden"> for {finding.identifier}</span>
        </button>
      </p>
    </form>
  );
}

/**
 * The file a rescan replaced or a deletion removed, where a Finding proposed Remediated for it was last reported (story
 * 39): its name, as text, and a download through the file endpoint, so what the old scan said can be checked. The
 * download is offered only when the server's `allowed.download` is true (ADR 0062); a file that was deleted (ticket 60),
 * or whose content was disposed of, is named only.
 */
function LastReportedIn({
  submissionId,
  file,
  refusal,
}: {
  submissionId: string;
  file: ReplacedFile;
  refusal: Refusal;
}) {
  if (!file.allowed.download) {
    return <p className="muted">Last reported in {file.name}, which can no longer be downloaded</p>;
  }
  async function save() {
    refusal.clear();
    try {
      saveFile(await fetchReportFileContent(submissionId, file));
    } catch (failure) {
      refusal.refuse(failure);
    }
  }

  return (
    <p className="muted">
      Last reported in {file.name}{" "}
      <button type="button" className="button button--secondary" onClick={() => void save()}>
        Download<span className="visually-hidden"> {file.name}</span>
      </button>
    </p>
  );
}

/**
 * The status proposed so far, its review, whether it was Bulk-set or made by a rescan, and what was proposed; or that there
 * is none yet.
 */
function StatusCell({
  submissionId,
  finding,
  onRefused,
}: {
  submissionId: string;
  finding: Finding;
  onRefused: () => void;
}) {
  const proposal = finding.currentProposal;
  // A refused download reads the list again, which can turn `allowed.download` false and take the button away, so its
  // problem is kept here, which stays mounted (ticket 75).
  const refusal = useRefusal(onRefused);
  if (!proposal) {
    return (
      <td>
        <span className="flag flag--warning">No status proposed</span>
      </td>
    );
  }
  return (
    <td>
      <strong>{statusSpec(proposal.status).label}</strong>
      {finding.reviewState ? <span className="muted"> · {REVIEW_LABELS[finding.reviewState]}</span> : null}
      {proposal.batchId ? <span className="muted"> · Bulk-set</span> : null}
      <ProposedAsMark proposal={proposal} />
      <p className="muted finding-detail">{proposalDetail(proposal)}</p>
      {proposal.replacedFile ? (
        <LastReportedIn submissionId={submissionId} file={proposal.replacedFile} refusal={refusal} />
      ) : null}
      {refusal.problem ? <ErrorPanel problem={refusal.problem} /> : null}
    </td>
  );
}

/** What the report called the Finding, with its title and flags: Manually Entered, Tentative, a check that did not complete. */
function IdentifierCell({ finding }: { finding: Finding }) {
  return (
    <td className="mono">
      {finding.identifier}
      {finding.source === "MANUAL" ? (
        <>
          {" "}
          <span className="flag flag--warning">Manually Entered</span>
        </>
      ) : null}
      {finding.title !== null ? <p className="muted finding-detail">{finding.title}</p> : null}
      {finding.confidence === "TENTATIVE" ? (
        <>
          {" "}
          <span className="flag flag--warning">Tentative</span>
        </>
      ) : null}
      {finding.didNotComplete ? (
        <>
          {" "}
          <span className="flag flag--warning">Check did not complete</span>
        </>
      ) : null}
    </td>
  );
}

/**
 * Deletes a Finding entered by hand that has no status yet (ticket 60), once asked. A deleted one's row goes, so the
 * caller reads the list again and moves the focus; a refused one keeps its row, and its problem is held by the caller
 * (the list, which also has the row's problem when the row is gone), since the read that follows a refusal that says the
 * state moved can turn `allowed.delete` false and take this button away.
 */
function DeleteFinding({
  finding,
  refusal,
  onDeleted,
}: {
  finding: Finding;
  refusal: Refusal;
  onDeleted: (findingId: string) => void;
}) {
  async function remove(): Promise<boolean> {
    refusal.clear();
    try {
      await deleteManualFinding(finding.id);
    } catch (failure) {
      refusal.refuse(failure);
      return false;
    }
    onDeleted(finding.id);
    return true;
  }

  return (
    <p>
      <ConfirmDelete
        name={finding.identifier}
        what="Finding"
        consequence="Delete this Finding entered by mistake?"
        onDelete={remove}
      />
    </p>
  );
}

/**
 * One Finding as a row of the list, and the control to propose a status for it (stories 28 and 35): the severity, what the
 * report called it, where it was found, the status proposed so far with the review of it, and a select of the four statuses
 * that opens the fields the chosen one requires. A Finding entered by hand with no status yet can be deleted (ticket 60).
 * Every text was typed by a person or read from a report, so it is text.
 */
export function FindingRow({
  submissionId,
  finding,
  selected,
  onToggle,
  memos,
  classification,
  onProposed,
  onDeleted,
  deleteRefusal,
}: {
  submissionId: string;
  finding: Finding;
  /** Whether its tick box is ticked, for the bulk bar. */
  selected: boolean;
  onToggle: (findingId: string) => void;
  memos: readonly ReportFile[];
  classification: string;
  onProposed: () => void;
  /** The Finding was deleted: its row is about to go, so the list is read again and the focus moved. */
  onDeleted: (findingId: string) => void;
  /** The held refusal of this Finding's Delete, shown here, where the button was. */
  deleteRefusal: Refusal;
}) {
  const [chosen, setChosen] = useState<FindingStatus | "">("");
  const proposal = finding.currentProposal;
  const selectId = `${finding.id}-status`;
  const tickId = `${finding.id}-tick`;

  return (
    <>
      <tr className={selected ? "row--selected" : undefined}>
        <td>
          <Editable>
            <input id={tickId} type="checkbox" checked={selected} onChange={() => onToggle(finding.id)} />
            <label htmlFor={tickId} className="visually-hidden">
              Select {finding.identifier}
            </label>
          </Editable>
        </td>
        <td>
          <span className={severityClass(finding.severity)}>{SEVERITY_LABELS[finding.severity]}</span>
        </td>
        <IdentifierCell finding={finding} />
        <td className="mono">{finding.packageOrRule}</td>
        <td>{reportTitle(finding.reportType)}</td>
        <td>
          {finding.occurrenceCount}
          <span className="visually-hidden"> places</span>
        </td>
        <StatusCell submissionId={submissionId} finding={finding} onRefused={onProposed} />
        <td>
          <Editable>
            <label htmlFor={selectId} className="visually-hidden">
              Propose a status for {finding.identifier}
            </label>
            <select
              id={selectId}
              value={chosen}
              onChange={(event) => setChosen(event.target.value as FindingStatus | "")}
            >
              <option value="">{proposal ? "Change status…" : "Propose a status…"}</option>
              {STATUSES.map((status) => (
                <option key={status.value} value={status.value}>
                  {status.label}
                </option>
              ))}
            </select>
          </Editable>
          {finding.allowed.delete ? (
            <DeleteFinding finding={finding} refusal={deleteRefusal} onDeleted={onDeleted} />
          ) : null}
          {deleteRefusal.problem ? <ErrorPanel problem={deleteRefusal.problem} /> : null}
        </td>
      </tr>
      {chosen ? (
        <tr>
          <td colSpan={8}>
            <Editable>
              <ProposalForm
                key={chosen}
                finding={finding}
                status={chosen}
                memos={memos}
                classification={classification}
                onRefused={onProposed}
                onProposed={() => {
                  setChosen("");
                  onProposed();
                }}
              />
            </Editable>
          </td>
        </tr>
      ) : null}
    </>
  );
}
