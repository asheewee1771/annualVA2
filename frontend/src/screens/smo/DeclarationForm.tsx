import { useState } from "react";
import type { Readiness } from "../../api/findings.ts";
import { ApiError, type Problem } from "../../api/problem.ts";
import {
  fetchDeclarationText,
  submitSubmission,
  type DeclarationText,
  type Submission,
} from "../../api/submissions.ts";
import { ClassifiedField } from "../../components/ClassifiedField.tsx";
import { ErrorPanel } from "../../components/ErrorPanel.tsx";
import { useResource, type Resource } from "../../hooks/useResource.ts";
import { NotAllowedNow } from "../shared/NotAllowedNow.tsx";
import { ReasonList } from "../shared/ReasonList.tsx";

const UNREACHABLE: Problem = { type: "about:blank", title: "The server could not be reached", status: 0 };

/** The words of the first submit from Draft, and of a resubmit once Returned for Rework. */
const SUBMIT = { verb: "submit", button: "Submit for review", busy: "Submitting…" } as const;
const RESUBMIT = { verb: "resubmit", button: "Resubmit for review", busy: "Resubmitting…" } as const;

function wordsFor(submission: Submission) {
  return submission.state === "RETURNED_FOR_REWORK" ? RESUBMIT : SUBMIT;
}

/** The current wording, marked when it is a placeholder, and the tick box that accepts it. */
function DeclarationWording({
  text,
  ticked,
  busy,
  classification,
  onTick,
}: {
  text: DeclarationText;
  ticked: boolean;
  busy: boolean;
  classification: string;
  onTick: (ticked: boolean) => void;
}) {
  return (
    <>
      <p className="muted">
        Version {text.version}
        {text.placeholder ? (
          <>
            {" "}
            <span className="flag flag--warning">Placeholder wording, not yet agreed</span>
          </>
        ) : null}
      </p>
      <p className="declaration-text">{text.text}</p>
      <ClassifiedField label="I accept the Declaration" classification={classification} id="declaration-accepted">
        <input
          id="declaration-accepted"
          type="checkbox"
          checked={ticked}
          disabled={busy}
          onChange={(event) => onTick(event.target.checked)}
        />
      </ClassifiedField>
    </>
  );
}

/**
 * What the server says stands in the way of submitting. While this person may not submit it now (`allowed.submit`, ADR
 * 0062), the notice the screens show for a false key, and what the readiness read lists only as what is also left to do,
 * so it does not promise that clearing it is enough. Otherwise every reason the readiness read lists.
 */
function WhatStandsInTheWay({
  maySubmit,
  blockers,
  verb,
}: {
  maySubmit: boolean;
  blockers: Readiness["blockers"];
  verb: "submit" | "resubmit";
}) {
  const reasons =
    blockers.length > 0 ? (
      <div className="notice" role="status">
        <p>{maySubmit ? `Before you can ${verb}:` : "What is also left to do:"}</p>
        <ReasonList reasons={blockers} />
      </div>
    ) : null;
  return (
    <>
      {maySubmit ? null : <NotAllowedNow action={verb} />}
      {reasons}
    </>
  );
}

/**
 * The server's refusal of the latest submit, with every reason it listed; nothing when there is none. The screen shows
 * it, not the form, so that it stays when the VA Submission read again turns `allowed.edit` false and the form goes
 * (ADR 0062 item 1: a stale key pressed shows the server's problem).
 */
export function SubmitProblem({ problem }: { problem: Problem | undefined }) {
  if (!problem) return null;
  return (
    <>
      <ErrorPanel problem={problem} />
      {problem.reasons && problem.reasons.length > 0 ? <ReasonList reasons={problem.reasons} /> : null}
    </>
  );
}

/**
 * Submits with the version shown. The answer, a refusal's problem or none, goes to `onProblem`; after a refusal the
 * wording is read again and must be ticked again, and what stands in the way is read again. Either way `reload` reads
 * the VA Submission again, its state and Allowed Actions with it.
 */
function useSubmit(
  submissionId: string,
  declaration: Resource<DeclarationText>,
  readiness: Resource<Readiness>,
  reload: () => void,
  onProblem: (problem: Problem | undefined) => void,
) {
  const [ticked, setTicked] = useState(false);
  const [busy, setBusy] = useState(false);

  async function submit(version: number) {
    setBusy(true);
    onProblem(undefined);
    try {
      await submitSubmission(submissionId, version);
    } catch (failure) {
      onProblem(failure instanceof ApiError ? failure.problem : UNREACHABLE);
      setTicked(false);
      declaration.reload();
      readiness.reload();
    } finally {
      setBusy(false);
      reload();
    }
  }

  return { ticked, setTicked, busy, submit };
}

/**
 * The Declaration and Submit while the VA Submission is prepared or reworked (stories 40, 41 and 60): Submit for review
 * from Draft, Resubmit for review once Returned for Rework. It stays disabled, with every reason the server gives shown,
 * until the server's `allowed.submit` is true (ADR 0062), nothing stands in the way and the current wording is ticked;
 * the server checks again, and the screen shows its problem ({@link SubmitProblem}) if it refuses.
 */
export function DeclarationForm({
  submission,
  readiness,
  classification,
  reload,
  onProblem,
}: {
  submission: Submission;
  readiness: Resource<Readiness>;
  classification: string;
  /** Reads the VA Submission again after every submit, so its state and Allowed Actions are the server's again. */
  reload: () => void;
  /** The screen keeps a refused submit's problem (none while a submit is sent), outside what the key may hide. */
  onProblem: (problem: Problem | undefined) => void;
}) {
  const declaration = useResource(fetchDeclarationText);
  const { ticked, setTicked, busy, submit } = useSubmit(submission.id, declaration, readiness, reload, onProblem);
  const text = declaration.data;
  const blockers = readiness.data?.blockers ?? [];
  const ready = readiness.data !== undefined && blockers.length === 0;
  // Whether this person may submit it at all now is the server's (ADR 0062); what else stands in the way is the blockers.
  const maySubmit = submission.allowed.submit;
  const words = wordsFor(submission);

  return (
    <section className="card" aria-labelledby="declaration">
      <h3 id="declaration">Declaration</h3>
      {declaration.error ? <ErrorPanel problem={declaration.error.problem} /> : null}
      {text ? (
        <DeclarationWording
          text={text}
          ticked={ticked}
          busy={busy}
          classification={classification}
          onTick={setTicked}
        />
      ) : (
        <p className="muted">Loading the Declaration…</p>
      )}
      <WhatStandsInTheWay maySubmit={maySubmit} blockers={blockers} verb={words.verb} />
      <p>
        <button
          type="button"
          className="button"
          disabled={!maySubmit || !ready || !ticked || !text || busy}
          onClick={() => text && void submit(text.version)}
        >
          {busy ? words.busy : words.button}
        </button>
      </p>
    </section>
  );
}
