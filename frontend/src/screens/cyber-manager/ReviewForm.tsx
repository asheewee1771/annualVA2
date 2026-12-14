import { useState } from "react";
import { MAX_COMMENT_LENGTH, type ReviewDecision, type ReviewInput } from "../../api/findings.ts";
import { ClassifiedField } from "../../components/ClassifiedField.tsx";
import { ErrorPanel } from "../../components/ErrorPanel.tsx";
import { useRefusal, type Refusal } from "../../hooks/useRefusal.ts";

/**
 * Confirm or Dispute one item (story 50), or a whole Bulk-set batch (story 51): a comment box, required to Dispute and optional to confirm, labelled with what
 * it is about and its classification (IM8 dp-8) and limited to the server's length, and the two buttons. The server
 * decides what is kept and answers a problem, shown here and linked to the comment box, when it refuses. A refusal that
 * says the item changed or moved on since it was read (a new proposal or justification, or the VA Submission left In
 * Review) makes the screen read it again, as it does after a review. Where that read can turn the control's key false
 * and so unmount this form, the caller uses {@link HeldReviewForm}, keeps the refusal itself and shows the problem where
 * the form was.
 */
interface ReviewFormProps {
  idPrefix: string;
  /** What is reviewed, in words, for the comment's label and the buttons' accessible names. */
  subject: string;
  classification: string;
  send: (input: ReviewInput) => Promise<unknown>;
  onReviewed: () => void;
  /** Words after Confirm and Dispute on the buttons, such as " batch"; none for one item. */
  actionSuffix?: string;
}

/** The form with a refusal of its own, for a caller whose control is not taken away by the read that follows a refusal. */
export function ReviewForm(props: ReviewFormProps) {
  const refusal = useRefusal(props.onReviewed);
  return <HeldReviewForm {...props} refusal={refusal} />;
}

/** The form with the refusal held by the caller, which stays mounted when the form is taken away. */
export function HeldReviewForm({
  idPrefix,
  subject,
  classification,
  send,
  onReviewed,
  actionSuffix = "",
  refusal,
}: ReviewFormProps & { refusal: Refusal }) {
  const [comment, setComment] = useState("");
  const [busy, setBusy] = useState(false);
  const { problem, setProblem, refuse } = refusal;
  const commentId = `${idPrefix}-comment`;
  const problemId = `${idPrefix}-problem`;

  async function review(decision: ReviewDecision) {
    setBusy(true);
    setProblem(undefined);
    try {
      await send(comment.trim() === "" ? { decision } : { decision, comment });
      setComment("");
      onReviewed();
    } catch (failure) {
      refuse(failure);
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="review-form">
      <ClassifiedField
        label={`Comment on ${subject} (required to Dispute)`}
        classification={classification}
        id={commentId}
      >
        <textarea
          id={commentId}
          rows={2}
          maxLength={MAX_COMMENT_LENGTH}
          value={comment}
          aria-invalid={problem?.field === "comment"}
          aria-describedby={problem ? problemId : undefined}
          onChange={(event) => setComment(event.target.value)}
        />
      </ClassifiedField>
      {problem ? (
        <div id={problemId}>
          <ErrorPanel problem={problem} />
        </div>
      ) : null}
      <p className="review-form__actions">
        <button type="button" className="button" disabled={busy} onClick={() => void review("CONFIRMED")}>
          Confirm{actionSuffix}
          <span className="visually-hidden"> {subject}</span>
        </button>{" "}
        <button
          type="button"
          className="button button--secondary"
          disabled={busy || comment.trim() === ""}
          onClick={() => void review("DISPUTED")}
        >
          Dispute{actionSuffix}
          <span className="visually-hidden"> {subject}</span>
        </button>
      </p>
    </div>
  );
}
