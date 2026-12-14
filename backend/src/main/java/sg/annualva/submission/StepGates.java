package sg.annualva.submission;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import sg.annualva.access.AccessGuard;
import sg.annualva.access.CurrentUser;
import sg.annualva.access.Need;
import sg.annualva.audit.AuditEvent;
import sg.annualva.audit.AuditLog;
import sg.annualva.audit.DetailKey;
import sg.annualva.cycle.CycleCalendar;
import sg.annualva.cycle.CyclePhase;
import sg.annualva.web.RejectedRequestException;
import sg.annualva.web.ResourceNotFoundException;

/**
 * What refuses a step of a VA Submission, and so what its caller may do to it now (ADR 0035 item 2, ADR 0042 item 1,
 * ADR 0062): the steps' gates, the one way a step command passes one ({@link #atStep}), the one place a person is
 * recorded at a step ({@link #stepped}), and the Allowed Actions the VA Submission read answers ({@link #allowed}). Each
 * rule is one statement that the command and the read both call: the gate's {@link Gate#refusal}, segregation of duties
 * ({@link SegregationOfDuties#require} and {@link SegregationOfDuties#conflictedAt}) and ownership
 * ({@link AccessGuard#scope}, which {@link AccessGuard#requireSystem} asks). The commands themselves stay in
 * {@link Submissions} and {@link Exemptions}.
 */
@Component
class StepGates {

    /** The code of every refusal by a gate, the closed Cycle's included. */
    private static final String NOT_ALLOWED_NOW = "invalid-transition";

    /**
     * How a step command holds the VA Submission's row: shared for a review, so that reviews run side by side,
     * exclusively for a move to another state, so that it waits for every review in progress and none starts until it
     * commits (ADR 0035 item 3).
     */
    enum Hold {
        SHARED,
        EXCLUSIVE
    }

    /** Why a gate refuses: the fixed reason its refusal is audited with, and the fixed sentence of its 409. */
    record Refused(String reason, String sentence) {}

    /**
     * After its VA Cycle closes no transition is accepted (story 68, ADR 0044): neither once the close is recorded nor
     * after the Cycle's close date before the lifecycle job records it. The one exception, a Q4 conditional Exemption's VA
     * recorded, confirmed or lapsed after the close (ADR 0051), passes a {@link Gate#afterClose} gate or is the lapse job,
     * neither of which asks this.
     */
    static final Refused CYCLE_CLOSED = new Refused("cycle-closed",
            "This VA Cycle is closed, so its VA Submissions take no more steps.");

    /**
     * What a step command checks beyond ownership and segregation of duties: the step it acts at, the states it acts
     * from, and the fixed reason and sentence of a refusal in any other state (ADR 0035 item 2, ADR 0042 item 1). The
     * access guard's need is the step's own.
     */
    record Gate(SubmissionStep step, Set<SubmissionState> from, String refusedReason, String refusedSentence,
            boolean openCycleOnly) {

        Gate {
            from = Set.copyOf(from);
        }

        /** A gate refused once the VA Submission's Cycle has closed (ADR 0044 item 6): every transition's. */
        Gate(SubmissionStep step, Set<SubmissionState> from, String refusedReason, String refusedSentence) {
            this(step, from, refusedReason, refusedSentence, true);
        }

        /**
         * The one kind of gate a closed Cycle does not refuse: a conditional Exemption's VA recorded or confirmed (ticket
         * 42), which the spec lets a Q4 System resolve after the close. It moves no state.
         */
        static Gate afterClose(SubmissionStep step, Set<SubmissionState> from, String refusedReason,
                String refusedSentence) {
            return new Gate(step, from, refusedReason, refusedSentence, false);
        }

        /**
         * Why the gate refuses a VA Submission in this state, its Cycle closed or not; empty when it lets it through. The
         * closed Cycle comes first, for a gate that asks it, then the state. The one rule {@link #atStep} refuses by and
         * {@link #allowed} reads (ADR 0062 item 2); {@code cycleClosed} is asked only when the gate needs it.
         */
        Optional<Refused> refusal(SubmissionState state, BooleanSupplier cycleClosed) {
            if (openCycleOnly && cycleClosed.getAsBoolean()) {
                return Optional.of(CYCLE_CLOSED);
            }
            return from.contains(state) ? Optional.empty() : Optional.of(new Refused(refusedReason, refusedSentence));
        }
    }

    /** Submitting: the SMO/Tech Lead, in Draft or Returned for Rework. */
    static final Gate SUBMITTING = new Gate(SubmissionStep.SUBMIT,
            Set.of(SubmissionState.DRAFT, SubmissionState.RETURNED_FOR_REWORK), "state-not-submittable",
            "This VA Submission can be submitted only from Draft or Returned for Rework.");

    /** Reviewing, returning and passing to endorsement: the Cyber Manager, In Review. */
    static final Gate REVIEWING = new Gate(SubmissionStep.REVIEW, Set.of(SubmissionState.IN_REVIEW),
            "state-not-reviewable",
            "This VA Submission can be reviewed, returned or passed to endorsement only while it is In Review.");

    /** Endorsing and returning for rework: a VA POC, Awaiting Endorsement. */
    static final Gate ENDORSING = new Gate(SubmissionStep.ENDORSE,
            Set.of(SubmissionState.AWAITING_ENDORSEMENT),
            "state-not-endorsable",
            "This VA Submission can be endorsed or returned by a VA POC only while it is Awaiting Endorsement.");

    /**
     * Starting: the SMO/Tech Lead, a System with no VA Submission or a Not Started one (one a rejected Exemption request
     * left). The command's refusal for any other state is this gate's, and the inbox's {@code start} key reads it
     * ({@link #inboxAllowed}); the command's insert and its take of a Not Started row settle a race.
     */
    static final Gate STARTING = new Gate(SubmissionStep.SUBMIT, Set.of(SubmissionState.NOT_STARTED),
            "already-started", "This System already has a VA Submission in this VA Cycle.");

    /** Requesting an Exemption: the SMO/Tech Lead, from any state before Endorsed in which nothing is pending. */
    static final Gate REQUESTING = new Gate(SubmissionStep.SUBMIT,
            Set.of(SubmissionState.NOT_STARTED, SubmissionState.DRAFT, SubmissionState.IN_REVIEW,
                    SubmissionState.RETURNED_FOR_REWORK, SubmissionState.AWAITING_ENDORSEMENT),
            "state-not-exemptible",
            "An Exemption can be requested only before the VA Submission is endorsed, and not while one is pending.");

    /**
     * Recording that a conditional Exemption's scheduled VA happened: the SMO/Tech Lead, while it is Exempted. Allowed
     * after the VA Cycle has closed (spec: a Q4 conditional Exemption resolves after the close; ADR 0044 item 6).
     */
    static final Gate RECORDING = Gate.afterClose(SubmissionStep.SUBMIT, Set.of(SubmissionState.EXEMPTED),
            "state-not-exempted", "The VA can be recorded only while the VA Submission is Exempted on a conditional "
            + "Exemption.");

    private static final Refused NOT_CONDITIONAL =
            new Refused("not-conditional", "This Exemption is not conditional: there is no VA to record.");

    static final Refused ALREADY_RECORDED =
            new Refused("already-recorded", "This Exemption's VA has been recorded already.");

    private static final Refused EXEMPTION_LAPSED = new Refused("exemption-lapsed",
            "This conditional Exemption lapsed: its VA was not recorded by its lapse date.");

    /**
     * Why a conditional Exemption's VA cannot be recorded, beyond its VA Submission's gate ({@link #RECORDING}): it is not
     * conditional (no lapse date), its VA is recorded already, or its lapse date has passed on {@code today}, the
     * Exemption lapsed whether the lapse job has run or not. The one rule {@link Exemptions#recordVa} refuses by and the
     * conditional Exemption's {@code recordVa} key reads (ADR 0062 item 2); empty when nothing stands in the way.
     */
    static Optional<Refused> recordingRefusal(ExemptionStore.Row exemption, LocalDate today) {
        LocalDate lapsesOn = exemption.lapsesOn();
        if (lapsesOn == null) {
            return Optional.of(NOT_CONDITIONAL);
        }
        if (exemption.vaRecordedAt() != null) {
            return Optional.of(ALREADY_RECORDED);
        }
        return today.isAfter(lapsesOn) ? Optional.of(EXEMPTION_LAPSED) : Optional.empty();
    }

    /**
     * A VA Submission that passed a {@link Gate}: its row held as {@code hold} says until the caller's transaction ends,
     * and the caller recorded at the gate's step. Only {@link #atStep} makes one, and only one held exclusively is moved.
     *
     * @param from the state it was found in, one of the gate's
     * @param refused the entry a later refusal of the same command is recorded as, before its reason
     */
    record AtStep(UUID submissionId, UUID systemId, Gate gate, SubmissionState from, AuditEvent refused, Hold hold) {}

    private final SubmissionStore store;
    private final CycleCalendar calendar;
    private final AccessGuard guard;
    private final CurrentUser user;
    private final AuditLog audit;
    private final Clock clock;
    private final SegregationOfDuties sod;

    StepGates(SubmissionStore store, CycleCalendar calendar, AccessGuard guard, CurrentUser user, AuditLog audit,
            Clock clock, SegregationOfDuties sod) {
        this.store = store;
        this.calendar = calendar;
        this.guard = guard;
        this.user = user;
        this.audit = audit;
        this.clock = clock;
        this.sod = sod;
    }

    /**
     * A step command's checks, in order (ADR 0035 item 2, ADR 0042 item 1): ownership (the step's need over the System;
     * any other is "not found", ADR 0013); then, with the VA Submission's row held as {@code hold} says until the caller's
     * transaction ends, segregation of duties (403 {@code sod-conflict}) and the gate's {@link Gate#refusal} (409
     * {@code invalid-transition}: the closed Cycle for a gate that asks it, then the state). Each refusal is audited in an
     * entry of its own, as {@code refusedAs} about the System and the VA Submission with a fixed reason. The caller is
     * then recorded at the gate's step ({@link #stepped}), kept only if their command commits.
     */
    AtStep atStep(UUID id, Gate gate, AuditEvent refusedAs, Hold hold) {
        SubmissionStore.Located located = store.locate(id).orElseThrow(ResourceNotFoundException::new);
        guard.requireSystem(located.systemId(), gate.step().need());
        SubmissionStore.Located held = (hold == Hold.EXCLUSIVE ? store.lockForMove(id) : store.lockForEdit(id))
                .orElseThrow(ResourceNotFoundException::new);
        AuditEvent refused = refusedAs.onSystem(held.systemId()).onSubmission(id);
        SubmissionState from = held.state();
        stepped(gate.step(), held.systemId(), id, refused, () -> gate.refusal(from, () -> cycleClosed(held.cycleYear()))
                .ifPresent(why -> {
                    throw refusedWith(refused, why.reason(), why.sentence());
                }));
        return new AtStep(id, held.systemId(), gate, from, refused, hold);
    }

    /**
     * The one place a person is recorded at a step of a VA Submission (ADR 0035 item 1): segregation of duties first (403
     * {@code sod-conflict}, audited as {@code refused}), then the command's own {@code checks} of the VA Submission, then
     * the caller recorded at the step, kept only if their command commits. Every step command comes here: through
     * {@link #atStep}, or, for a start, with the row it has just created or taken.
     */
    void stepped(SubmissionStep step, UUID systemId, UUID id, AuditEvent refused, Runnable checks) {
        sod.require(step, systemId, id, refused);
        checks.run();
        store.recordParticipation(id, user.id(), step, clock.instant());
    }

    /**
     * The caller's Allowed Actions on a VA Submission (ADR 0062 item 6), by the rules its commands refuse by:
     * {@code edit} by {@link Submissions#lockForEdit}'s ({@link #mayEdit}), and each step's key by {@link #atStep}'s
     * ({@link #mayPass}). The submitting gate asks the same ownership and states as {@code edit}, so {@code submit} is
     * never true without it.
     */
    Submissions.Allowed allowed(SubmissionStore.Row row) {
        return new Submissions.Allowed(mayEdit(row.systemId(), row.state()), mayPass(SUBMITTING, row),
                mayPass(REVIEWING, row), mayPass(ENDORSING, row));
    }

    /**
     * Whether the caller may record that this conditional Exemption's VA happened (the {@code recordVa} key): its VA
     * Submission passes the {@link #RECORDING} gate ({@link #mayPass}) and {@link #recordingRefusal} refuses nothing on
     * today's business date, read from the clock.
     */
    boolean mayRecordVa(SubmissionStore.Row submission, ExemptionStore.Row exemption) {
        return mayPass(RECORDING, submission) && recordingRefusal(exemption, calendar.today()).isEmpty();
    }

    /**
     * The SMO inbox's Allowed Actions for these Systems in one Cycle, from their VA Submissions there (a System with none
     * is Not Started): {@code start} by {@link #STARTING}'s state and {@code requestExemption} by {@link #REQUESTING}'s,
     * each with the open Cycle and segregation of duties at the submitting step, which {@link Submissions#start} and
     * {@link Exemptions#request} refuse by ({@link #atStep} for the request; the start records the caller through
     * {@link #stepped}). Ownership is the caller's SMO/Tech Lead scope. Segregation of duties is asked once for all the
     * Systems ({@link SegregationOfDuties#conflictedSystems}).
     */
    Map<UUID, Submissions.InboxAllowed> inboxAllowed(Collection<UUID> systemIds, int cycleYear,
            Map<UUID, SubmissionStore.Row> submissions) {
        var mine = guard.scope(Need.SUBMIT);
        Map<UUID, @Nullable UUID> submissionBySystem = new HashMap<>();
        for (UUID id : systemIds) {
            if (mine.contains(id)) {
                SubmissionStore.Row row = submissions.get(id);
                submissionBySystem.put(id, row == null ? null : row.id());
            }
        }
        Set<UUID> conflicted = sod.conflictedSystems(submissionBySystem, SubmissionStep.SUBMIT);
        boolean cycleClosed = cycleClosed(cycleYear);
        Map<UUID, Submissions.InboxAllowed> answers = new HashMap<>();
        for (UUID id : systemIds) {
            SubmissionStore.Row row = submissions.get(id);
            SubmissionState state = row == null ? SubmissionState.NOT_STARTED : row.state();
            boolean mayAct = submissionBySystem.containsKey(id) && !conflicted.contains(id);
            answers.put(id, new Submissions.InboxAllowed(
                    mayAct && STARTING.refusal(state, () -> cycleClosed).isEmpty(),
                    mayAct && REQUESTING.refusal(state, () -> cycleClosed).isEmpty()));
        }
        return answers;
    }

    /**
     * Whether {@link Submissions#lockForEdit} and {@link Submissions#precheckEdit} would let the caller write: they are
     * the System's SMO/Tech Lead, and the VA Submission is in a state it is prepared in ({@link #editable}). It is the
     * {@code edit} key, for the VA Submission's own read ({@link #allowed}) and for a read of what hangs off it that
     * needs no other key ({@link Submissions#mayEdit}).
     */
    boolean mayEdit(UUID systemId, SubmissionState state) {
        return guard.scope(Need.SUBMIT).contains(systemId) && editable(state);
    }

    /**
     * Whether {@link #atStep} would let the caller through this gate now: ownership (the step's need over the System),
     * no {@link Gate#refusal}, and no segregation-of-duties conflict at its step ({@link SegregationOfDuties#conflictedAt},
     * the statement {@link SegregationOfDuties#require} refuses by). Read without the lock, recording nothing; the Cycle
     * and segregation of duties are read only once the cheaper checks pass.
     */
    private boolean mayPass(Gate gate, SubmissionStore.Row row) {
        return guard.scope(gate.step().need()).contains(row.systemId())
                && gate.refusal(row.state(), () -> cycleClosed(row.cycleYear())).isEmpty()
                && sod.conflictedAt(List.of(row.id()), gate.step()).isEmpty();
    }

    /**
     * The states in which the SMO/Tech Lead is still preparing the VA Submission (story 20): those it is submitted from.
     */
    static boolean editable(SubmissionState state) {
        return SUBMITTING.from().contains(state);
    }

    /**
     * Refuses a command that may create a VA Submission, and so passes no gate (a start, an Exemption request), once its
     * VA Cycle has closed: audited in an entry of its own as {@code refused} with {@code reason} {@code cycle-closed},
     * then 409 {@code invalid-transition}, as a gate refuses it ({@link #CYCLE_CLOSED}).
     */
    void requireOpenCycle(int cycleYear, AuditEvent refused) {
        if (cycleClosed(cycleYear)) {
            throw refusedWith(refused, CYCLE_CLOSED.reason(), CYCLE_CLOSED.sentence());
        }
    }

    /** Whether the VA Cycle has closed today, its close recorded or not (ADR 0044); a Cycle the app does not run has. */
    private boolean cycleClosed(int cycleYear) {
        return calendar.cycle(cycleYear).map(cycle -> cycle.phaseOn(calendar.today()) == CyclePhase.CLOSED)
                .orElse(true);
    }

    /** Audits the refusal in a transaction of its own, then answers 409; the reason and sentence are fixed text. */
    RejectedRequestException refusedWith(AuditEvent refused, String reason, String detail) {
        audit.recordIndependently(refused.with(DetailKey.REASON, reason));
        return new RejectedRequestException(HttpStatus.CONFLICT, NOT_ALLOWED_NOW, detail);
    }
}
