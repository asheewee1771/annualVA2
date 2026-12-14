import { request } from "./client.ts";
import type { ReportType } from "./reportFiles.ts";

/**
 * Where a VA Submission is in its life. A System with none is Not Started; so is one an Exemption request created once
 * the request is rejected, which Start then takes.
 */
export type SubmissionState =
  | "NOT_STARTED"
  | "DRAFT"
  | "IN_REVIEW"
  | "RETURNED_FOR_REWORK"
  | "AWAITING_ENDORSEMENT"
  | "ENDORSED"
  | "EXEMPTION_REQUESTED"
  | "EXEMPTED"
  | "WITHDRAWN"
  | "NOT_ENDORSED";

/**
 * What the signed-in person may do to the VA Submission now, as the server works it out by the rule its commands refuse
 * by (Allowed Actions, ADR 0062). A screen offers a control only when its key is true; the command still decides, and a
 * stale key pressed shows the server's problem. Step-up is not part of any key.
 */
interface SubmissionAllowed {
  /** Change what the SMO/Tech Lead prepares: files, Findings, proposals, scan dates, Scan Report modes. */
  edit: boolean;
  /** Submit it for review; what else stands in the way is in the readiness read's blockers. */
  submit: boolean;
  /** Review it: Findings, batches, justifications, return for rework and Finish review. */
  review: boolean;
  /** Endorse it, or return it for rework as a VA POC. */
  endorse: boolean;
}

/** The steps at which a person acts on a VA Submission. */
export type SubmissionStep = "SUBMIT" | "REVIEW" | "ENDORSE";

/** One person's first action at a step (segregation of duties). The person is an id, never a name or email. */
export interface Acted {
  step: SubmissionStep;
  userId: string;
  /** An instant (UTC). */
  at: string;
}

/** The Declaration as accepted at the latest submit: the exact wording of its version, who accepted it and when. */
export interface AcceptedDeclaration {
  version: number;
  text: string;
  /** A user id, never a name or email. */
  acceptedBy: string;
  /** An instant (UTC). */
  acceptedAt: string;
}

/** A VA Submission. Dates are business dates (YYYY-MM-DD, Asia/Singapore). */
export interface Submission {
  id: string;
  /** The System's own id (not its System ID). */
  systemId: string;
  cycle: number;
  quarter: number;
  state: SubmissionState;
  /** Its current window passed without the next step; nothing locks. */
  overdue: boolean;
  /** When the Overdue flag was set (an instant, UTC); null while it is clear. */
  overdueSince: string | null;
  endorsedLate: boolean;
  submitDue: string;
  reviewDue: string;
  endorseDue: string;
  /** When it was started (an instant, UTC); null for a System its VA Cycle's close found Not Started. */
  startedAt: string | null;
  /** When it was last submitted for review (an instant, UTC); null until it is. */
  submittedAt: string | null;
  /** The Declaration accepted at its latest submit; null until it is submitted. */
  declaration: AcceptedDeclaration | null;
  acted: Acted[];
  /** Its latest Exemption approved on a scheduled VA: still conditional, confirmed or lapsed; null when it has none. */
  conditionalExemption: ConditionalExemption | null;
  /** What the signed-in person may do to it now (ADR 0062): the screens offer their controls from this, never the state. */
  allowed: SubmissionAllowed;
}

/** Where an Exemption approved on a scheduled VA stands. Dates are business dates; times are instants (UTC). */
export interface ConditionalExemption {
  id: string;
  /** The day the VA was scheduled for. */
  vaDate: string;
  /** The last day the VA may be recorded by; the next day it lapses. */
  lapsesOn: string;
  /** The day the SMO/Tech Lead recorded it happened; null until then. */
  vaHappenedOn: string | null;
  vaRecordedAt: string | null;
  confirmedAt: string | null;
  lapsedAt: string | null;
  /** Neither confirmed nor lapsed yet. */
  conditional: boolean;
  /** What the signed-in person may do to it now (ADR 0062). */
  allowed: ExemptionAllowed;
}

/**
 * Record that the scheduled VA happened: the System's SMO/Tech Lead, its VA Submission Exempted, no segregation-of-duties
 * conflict, nothing recorded yet and the lapse date not passed today (false the day after it, before the lapse job runs).
 */
interface ExemptionAllowed {
  recordVa: boolean;
}

/** The fixed Declaration wording the SMO/Tech Lead accepts when submitting. */
export interface DeclarationText {
  version: number;
  text: string;
  /** True while the wording is not the agreed one: the screen marks it. */
  placeholder: boolean;
}

/**
 * POST /api/submissions: the SMO/Tech Lead starts the VA Submission for one of their Systems. The server answers 409
 * `invalid-transition` when it was started already, so a double click never makes a second one.
 */
export function startSubmission(systemId: string, cycle?: number): Promise<Submission> {
  return request<Submission>("POST", "/api/submissions", cycle === undefined ? { systemId } : { systemId, cycle });
}

/** GET /api/submissions/{id}: for anyone who may see the System. */
export function fetchSubmission(id: string): Promise<Submission> {
  return request<Submission>("GET", `/api/submissions/${encodeURIComponent(id)}`);
}

/** GET /api/declaration-text: the wording to accept now. */
export function fetchDeclarationText(): Promise<DeclarationText> {
  return request<DeclarationText>("GET", "/api/declaration-text");
}

/**
 * POST /api/submissions/{id}/return: back to the SMO/Tech Lead for rework (blank sends no comment).
 *
 * - The Cyber Manager returns it from In Review with what is Disputed attached; the comment is optional. The server
 *   answers 409 `nothing-disputed` when nothing is Disputed, and 409 `invalid-transition` once it is not In Review.
 * - A VA POC returns it from Awaiting Endorsement; the comment is required (400 `invalid-field` without one). A step-up
 *   action: 403 `step-up-required` without a sign-in from the last five minutes, 403 `sod-conflict` when this VA POC
 *   acted at, or is assigned to, another step of it, and 409 `invalid-transition` once it is not Awaiting Endorsement.
 */
export function returnForRework(id: string, comment: string): Promise<Submission> {
  return request<Submission>(
    "POST",
    `/api/submissions/${encodeURIComponent(id)}/return`,
    comment.trim() === "" ? {} : { comment },
  );
}

/**
 * POST /api/submissions/{id}/pass-to-endorsement: the Cyber Manager passes it to the VA POCs. The server answers 409
 * `not-confirmed` with what is still unconfirmed (`reasons`), and 409 `invalid-transition` once it is not In Review.
 */
export function passToEndorsement(id: string): Promise<Submission> {
  return request<Submission>("POST", `/api/submissions/${encodeURIComponent(id)}/pass-to-endorsement`, {});
}

/**
 * POST /api/submissions/{id}/endorse: a VA POC endorses it (Endorsed Late after the Quarter's last day). A step-up action:
 * the server answers 403 `step-up-required` without a sign-in from the last five minutes, 403 `sod-conflict` when this
 * VA POC acted at, or is assigned to, another step of it, and 409 `invalid-transition` once it is not Awaiting
 * Endorsement.
 */
export function endorseSubmission(id: string): Promise<Submission> {
  return request<Submission>("POST", `/api/submissions/${encodeURIComponent(id)}/endorse`, {});
}

/**
 * A return for rework as kept: who returned it and when, what they wrote, and what was Disputed then, each item named by
 * the review that Disputed it. The comment is what a person typed: text only.
 */
export interface SubmissionReturn {
  id: string;
  /** The step it was returned at: REVIEW (the Cyber Manager) or ENDORSE (a VA POC). */
  step: SubmissionStep;
  /**
   * Null when the Cyber Manager gave none, as each Dispute carries its own; a VA POC's return always has one, as it
   * attaches nothing else.
   */
  comment: string | null;
  /** A user id, never a name or email. */
  returnedBy: string;
  /** An instant (UTC). */
  returnedAt: string;
  disputedFindings: { findingId: string; reviewId: string }[];
  disputedReports: { reportType: ReportType; reviewId: string }[];
}

/** GET /api/submissions/{id}/returns: the returns of the VA Submission, the latest first. */
export function fetchReturns(id: string): Promise<SubmissionReturn[]> {
  return request<SubmissionReturn[]>("GET", `/api/submissions/${encodeURIComponent(id)}/returns`);
}

/**
 * POST /api/submissions/{id}/submit: submits for review with the Declaration of this version ticked. The server answers
 * 409 `not-ready` with every reason it cannot be submitted yet (`reasons`), and 409 `invalid-transition` once it is not
 * in Draft or Returned for Rework.
 */
export function submitSubmission(id: string, declarationVersion: number): Promise<Submission> {
  return request<Submission>("POST", `/api/submissions/${encodeURIComponent(id)}/submit`, {
    declarationAccepted: true,
    declarationVersion,
  });
}
