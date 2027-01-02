#![forbid(unsafe_code)]

//! Pure run-state transitions. This crate performs no I/O, clock reads,
//! random generation, cryptography, or external work.

use std::fmt;

const INITIAL_RETRY_DELAY: i64 = 30;
const MAX_RETRY_DELAY: i64 = 3_600;

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum RunStatus {
    Pending,
    Running,
    RetryWait,
    AwaitingApproval,
    Succeeded,
    Failed,
    Cancelled,
}

impl RunStatus {
    pub fn is_terminal(self) -> bool {
        matches!(self, Self::Succeeded | Self::Failed | Self::Cancelled)
    }
}

#[derive(Clone, Debug, Eq, PartialEq)]
pub struct RunSnapshot {
    pub id: String,
    pub status: RunStatus,
    pub attempt: u32,
    pub max_attempts: u32,
    pub available_at: i64,
    pub lease_expires_at: Option<i64>,
    pub approval_digest: Option<String>,
    pub approved_digest: Option<String>,
    pub finished_at: Option<i64>,
}

impl RunSnapshot {
    pub fn new(
        id: impl Into<String>,
        available_at: i64,
        max_attempts: u32,
    ) -> Result<Self, TransitionError> {
        if max_attempts == 0 {
            return Err(TransitionError::InvalidAttemptLimit);
        }
        let value = Self {
            id: id.into(),
            status: RunStatus::Pending,
            attempt: 0,
            max_attempts,
            available_at,
            lease_expires_at: None,
            approval_digest: None,
            approved_digest: None,
            finished_at: None,
        };
        value.validate()?;
        Ok(value)
    }

    fn validate(&self) -> Result<(), TransitionError> {
        if self.id.trim().is_empty() || self.max_attempts == 0 || self.attempt > self.max_attempts {
            return Err(TransitionError::InvalidSnapshot);
        }
        if (self.status == RunStatus::Running) != self.lease_expires_at.is_some()
            || (self.status == RunStatus::AwaitingApproval) != self.approval_digest.is_some()
            || self.status.is_terminal() != self.finished_at.is_some()
        {
            return Err(TransitionError::InvalidSnapshot);
        }
        Ok(())
    }
}

#[derive(Clone, Debug, Eq, PartialEq)]
pub enum RunCommand {
    Claim {
        now: i64,
        lease_seconds: i64,
    },
    Heartbeat {
        now: i64,
        lease_seconds: i64,
    },
    RequestApproval {
        now: i64,
        action_digest: String,
    },
    DecideApproval {
        now: i64,
        action_digest: String,
        approved: bool,
    },
    Complete {
        now: i64,
        succeeded: bool,
        has_non_empty_result: bool,
        executed_action_digest: Option<String>,
    },
    Cancel {
        now: i64,
    },
    LeaseExpired {
        now: i64,
    },
}

#[derive(Clone, Debug, Eq, PartialEq)]
pub enum RunEffect {
    LeaseIssued {
        expires_at: i64,
    },
    LeaseExtended {
        expires_at: i64,
    },
    ApprovalRequested {
        action_digest: String,
        requested_at: i64,
    },
    ApprovalGranted {
        action_digest: String,
    },
    ApprovalDenied,
    RunSucceeded,
    RetryScheduled {
        available_at: i64,
    },
    RunFailed,
    RunCancelled,
}

#[derive(Clone, Debug, Eq, PartialEq)]
pub struct Transition {
    pub next: RunSnapshot,
    pub effects: Vec<RunEffect>,
}

#[derive(Clone, Debug, Eq, PartialEq)]
pub enum TransitionError {
    InvalidSnapshot,
    InvalidAttemptLimit,
    InvalidLeaseDuration,
    TimestampOverflow,
    NotClaimable,
    NotRunning,
    LeaseExpired,
    NotAwaitingApproval,
    InvalidActionDigest,
    ApprovalDigestMismatch,
    SuccessfulRunRequiresResult,
    ExecutedActionDoesNotMatchApproval,
    NotCancellable,
    LeaseHasNotExpired,
}

impl fmt::Display for TransitionError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        let message = match self {
            Self::InvalidSnapshot => "run snapshot violates state invariants",
            Self::InvalidAttemptLimit => "max_attempts must be greater than zero",
            Self::InvalidLeaseDuration => "lease duration must be greater than zero",
            Self::TimestampOverflow => "timestamp arithmetic overflowed",
            Self::NotClaimable => "run is not due or has exhausted its attempts",
            Self::NotRunning => "run is not running",
            Self::LeaseExpired => "worker lease is invalid or expired",
            Self::NotAwaitingApproval => "run is not awaiting approval",
            Self::InvalidActionDigest => "action digest must contain 64 hexadecimal characters",
            Self::ApprovalDigestMismatch => "approval does not match the pending action",
            Self::SuccessfulRunRequiresResult => "successful runs require a non-empty result",
            Self::ExecutedActionDoesNotMatchApproval => "executed action does not match approval",
            Self::NotCancellable => "run is missing or no longer cancellable",
            Self::LeaseHasNotExpired => "worker lease has not expired",
        };
        f.write_str(message)
    }
}
impl std::error::Error for TransitionError {}

/// Reduce one command into a new snapshot and explicit effects.
/// The caller coordinates persistence and effects transactionally. The effect
/// driver generates lease secrets and stores only their cryptographic digests.
pub fn transition(
    current: &RunSnapshot,
    command: RunCommand,
) -> Result<Transition, TransitionError> {
    current.validate()?;
    let mut next = current.clone();
    let effects = match command {
        RunCommand::Claim { now, lease_seconds } => {
            if !matches!(next.status, RunStatus::Pending | RunStatus::RetryWait)
                || next.available_at > now
                || next.attempt >= next.max_attempts
            {
                return Err(TransitionError::NotClaimable);
            }
            let expiry = lease_expiry(now, lease_seconds)?;
            next.status = RunStatus::Running;
            next.attempt = next
                .attempt
                .checked_add(1)
                .ok_or(TransitionError::TimestampOverflow)?;
            next.lease_expires_at = Some(expiry);
            vec![RunEffect::LeaseIssued { expires_at: expiry }]
        }
        RunCommand::Heartbeat { now, lease_seconds } => {
            require_active_lease(&next, now)?;
            let expiry = lease_expiry(now, lease_seconds)?;
            next.lease_expires_at = Some(expiry);
            vec![RunEffect::LeaseExtended { expires_at: expiry }]
        }
        RunCommand::RequestApproval { now, action_digest } => {
            require_active_lease(&next, now)?;
            validate_digest(&action_digest)?;
            next.status = RunStatus::AwaitingApproval;
            next.lease_expires_at = None;
            next.approval_digest = Some(action_digest.clone());
            next.approved_digest = None;
            vec![RunEffect::ApprovalRequested {
                action_digest,
                requested_at: now,
            }]
        }
        RunCommand::DecideApproval {
            now,
            action_digest,
            approved,
        } => {
            if next.status != RunStatus::AwaitingApproval {
                return Err(TransitionError::NotAwaitingApproval);
            }
            if next.approval_digest.as_deref() != Some(action_digest.as_str()) {
                return Err(TransitionError::ApprovalDigestMismatch);
            }
            if approved {
                next.status = RunStatus::Pending;
                next.available_at = now;
                next.approval_digest = None;
                next.approved_digest = Some(action_digest.clone());
                vec![RunEffect::ApprovalGranted { action_digest }]
            } else {
                next.status = RunStatus::Cancelled;
                next.approval_digest = None;
                next.approved_digest = None;
                next.finished_at = Some(now);
                vec![RunEffect::ApprovalDenied]
            }
        }
        RunCommand::Complete {
            now,
            succeeded,
            has_non_empty_result,
            executed_action_digest,
        } => {
            require_active_lease(&next, now)?;
            if succeeded {
                if !has_non_empty_result {
                    return Err(TransitionError::SuccessfulRunRequiresResult);
                }
                if next
                    .approved_digest
                    .as_deref()
                    .is_some_and(|approved| executed_action_digest.as_deref() != Some(approved))
                {
                    return Err(TransitionError::ExecutedActionDoesNotMatchApproval);
                }
                next.status = RunStatus::Succeeded;
                next.lease_expires_at = None;
                next.finished_at = Some(now);
                vec![RunEffect::RunSucceeded]
            } else {
                schedule_retry_or_fail(&mut next, now)?
            }
        }
        RunCommand::Cancel { now } => {
            if !matches!(
                next.status,
                RunStatus::Pending | RunStatus::RetryWait | RunStatus::AwaitingApproval
            ) {
                return Err(TransitionError::NotCancellable);
            }
            next.status = RunStatus::Cancelled;
            next.lease_expires_at = None;
            next.approval_digest = None;
            next.approved_digest = None;
            next.finished_at = Some(now);
            vec![RunEffect::RunCancelled]
        }
        RunCommand::LeaseExpired { now } => {
            if next.status != RunStatus::Running {
                return Err(TransitionError::NotRunning);
            }
            if next.lease_expires_at.is_some_and(|expiry| expiry > now) {
                return Err(TransitionError::LeaseHasNotExpired);
            }
            schedule_retry_or_fail(&mut next, now)?
        }
    };
    next.validate()?;
    Ok(Transition { next, effects })
}

fn lease_expiry(now: i64, duration: i64) -> Result<i64, TransitionError> {
    if duration <= 0 {
        return Err(TransitionError::InvalidLeaseDuration);
    }
    now.checked_add(duration)
        .ok_or(TransitionError::TimestampOverflow)
}

fn require_active_lease(run: &RunSnapshot, now: i64) -> Result<(), TransitionError> {
    if run.status != RunStatus::Running {
        return Err(TransitionError::NotRunning);
    }
    match run.lease_expires_at {
        Some(expiry) if expiry > now => Ok(()),
        _ => Err(TransitionError::LeaseExpired),
    }
}

fn validate_digest(digest: &str) -> Result<(), TransitionError> {
    if digest.len() != 64 || !digest.bytes().all(|byte| byte.is_ascii_hexdigit()) {
        return Err(TransitionError::InvalidActionDigest);
    }
    Ok(())
}

fn schedule_retry_or_fail(
    run: &mut RunSnapshot,
    now: i64,
) -> Result<Vec<RunEffect>, TransitionError> {
    run.lease_expires_at = None;
    if run.attempt < run.max_attempts {
        let exponent = run.attempt.saturating_sub(1).min(31);
        let delay = INITIAL_RETRY_DELAY
            .saturating_mul(1_i64 << exponent)
            .min(MAX_RETRY_DELAY);
        let available_at = now
            .checked_add(delay)
            .ok_or(TransitionError::TimestampOverflow)?;
        run.status = RunStatus::RetryWait;
        run.available_at = available_at;
        Ok(vec![RunEffect::RetryScheduled { available_at }])
    } else {
        run.status = RunStatus::Failed;
        run.finished_at = Some(now);
        Ok(vec![RunEffect::RunFailed])
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    const A: &str = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
    const B: &str = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";

    fn pending(max: u32) -> RunSnapshot {
        RunSnapshot::new("r1", 100, max).unwrap()
    }
    fn running(max: u32) -> RunSnapshot {
        transition(
            &pending(max),
            RunCommand::Claim {
                now: 100,
                lease_seconds: 120,
            },
        )
        .unwrap()
        .next
    }

    #[test]
    fn claim_is_due_bounded_and_increments_attempt() {
        assert_eq!(
            transition(
                &pending(2),
                RunCommand::Claim {
                    now: 99,
                    lease_seconds: 120
                }
            )
            .unwrap_err(),
            TransitionError::NotClaimable
        );
        let claimed = transition(
            &pending(2),
            RunCommand::Claim {
                now: 100,
                lease_seconds: 120,
            },
        )
        .unwrap();
        assert_eq!(
            (
                claimed.next.status,
                claimed.next.attempt,
                claimed.next.lease_expires_at
            ),
            (RunStatus::Running, 1, Some(220))
        );
        assert_eq!(
            claimed.effects,
            vec![RunEffect::LeaseIssued { expires_at: 220 }]
        );
    }

    #[test]
    fn heartbeat_requires_live_lease_and_positive_duration() {
        let extended = transition(
            &running(2),
            RunCommand::Heartbeat {
                now: 150,
                lease_seconds: 120,
            },
        )
        .unwrap();
        assert_eq!(extended.next.lease_expires_at, Some(270));
        assert_eq!(
            transition(
                &running(2),
                RunCommand::Heartbeat {
                    now: 220,
                    lease_seconds: 120
                }
            )
            .unwrap_err(),
            TransitionError::LeaseExpired
        );
        assert_eq!(
            transition(
                &pending(2),
                RunCommand::Claim {
                    now: 100,
                    lease_seconds: 0
                }
            )
            .unwrap_err(),
            TransitionError::InvalidLeaseDuration
        );
    }

    #[test]
    fn approval_is_digest_bound_and_releases_worker_lease() {
        let waiting = transition(
            &running(2),
            RunCommand::RequestApproval {
                now: 150,
                action_digest: A.into(),
            },
        )
        .unwrap()
        .next;
        assert_eq!(waiting.status, RunStatus::AwaitingApproval);
        assert_eq!(waiting.lease_expires_at, None);
        assert_eq!(
            transition(
                &waiting,
                RunCommand::DecideApproval {
                    now: 160,
                    action_digest: B.into(),
                    approved: true
                }
            )
            .unwrap_err(),
            TransitionError::ApprovalDigestMismatch
        );
        let approved = transition(
            &waiting,
            RunCommand::DecideApproval {
                now: 160,
                action_digest: A.into(),
                approved: true,
            },
        )
        .unwrap()
        .next;
        assert_eq!(
            (
                approved.status,
                approved.available_at,
                approved.approved_digest.as_deref()
            ),
            (RunStatus::Pending, 160, Some(A))
        );
    }

    #[test]
    fn denial_cancels_and_success_requires_exact_approved_action() {
        let waiting = transition(
            &running(2),
            RunCommand::RequestApproval {
                now: 150,
                action_digest: A.into(),
            },
        )
        .unwrap()
        .next;
        let denied = transition(
            &waiting,
            RunCommand::DecideApproval {
                now: 160,
                action_digest: A.into(),
                approved: false,
            },
        )
        .unwrap()
        .next;
        assert_eq!(denied.status, RunStatus::Cancelled);
        assert_eq!(denied.finished_at, Some(160));

        let approved = transition(
            &waiting,
            RunCommand::DecideApproval {
                now: 160,
                action_digest: A.into(),
                approved: true,
            },
        )
        .unwrap()
        .next;
        let claimed = transition(
            &approved,
            RunCommand::Claim {
                now: 160,
                lease_seconds: 120,
            },
        )
        .unwrap()
        .next;
        assert_eq!(
            transition(
                &claimed,
                RunCommand::Complete {
                    now: 170,
                    succeeded: true,
                    has_non_empty_result: true,
                    executed_action_digest: Some(B.into())
                }
            )
            .unwrap_err(),
            TransitionError::ExecutedActionDoesNotMatchApproval
        );
        let done = transition(
            &claimed,
            RunCommand::Complete {
                now: 170,
                succeeded: true,
                has_non_empty_result: true,
                executed_action_digest: Some(A.into()),
            },
        )
        .unwrap()
        .next;
        assert_eq!(done.status, RunStatus::Succeeded);
        assert_eq!(done.finished_at, Some(170));
    }

    #[test]
    fn successful_completion_requires_non_empty_result() {
        assert_eq!(
            transition(
                &running(2),
                RunCommand::Complete {
                    now: 150,
                    succeeded: true,
                    has_non_empty_result: false,
                    executed_action_digest: None
                }
            )
            .unwrap_err(),
            TransitionError::SuccessfulRunRequiresResult
        );
    }

    #[test]
    fn retry_backoff_is_exponential_and_capped() {
        let first = transition(
            &running(3),
            RunCommand::Complete {
                now: 150,
                succeeded: false,
                has_non_empty_result: false,
                executed_action_digest: None,
            },
        )
        .unwrap()
        .next;
        assert_eq!(
            (first.status, first.available_at),
            (RunStatus::RetryWait, 180)
        );
        let second = transition(
            &first,
            RunCommand::Claim {
                now: 180,
                lease_seconds: 120,
            },
        )
        .unwrap()
        .next;
        let retry = transition(
            &second,
            RunCommand::Complete {
                now: 190,
                succeeded: false,
                has_non_empty_result: false,
                executed_action_digest: None,
            },
        )
        .unwrap()
        .next;
        assert_eq!(retry.available_at, 250);
        assert_eq!(retry_delay(u32::MAX), MAX_RETRY_DELAY);
    }

    fn retry_delay(attempt: u32) -> i64 {
        let exponent = attempt.saturating_sub(1).min(31);
        INITIAL_RETRY_DELAY
            .saturating_mul(1_i64 << exponent)
            .min(MAX_RETRY_DELAY)
    }

    #[test]
    fn expired_lease_retries_then_fails_at_attempt_limit() {
        assert_eq!(
            transition(&running(1), RunCommand::LeaseExpired { now: 220 })
                .unwrap()
                .next
                .status,
            RunStatus::Failed
        );
        let retry = transition(&running(2), RunCommand::LeaseExpired { now: 220 })
            .unwrap()
            .next;
        assert_eq!(
            (retry.status, retry.available_at),
            (RunStatus::RetryWait, 250)
        );
    }

    #[test]
    fn cancellation_only_applies_before_execution() {
        assert_eq!(
            transition(&running(2), RunCommand::Cancel { now: 150 }).unwrap_err(),
            TransitionError::NotCancellable
        );
        assert_eq!(
            transition(&pending(2), RunCommand::Cancel { now: 150 })
                .unwrap()
                .next
                .status,
            RunStatus::Cancelled
        );
    }

    #[test]
    fn malformed_digests_and_timestamp_overflow_fail_closed() {
        assert_eq!(
            transition(
                &running(2),
                RunCommand::RequestApproval {
                    now: 150,
                    action_digest: "bad".into()
                }
            )
            .unwrap_err(),
            TransitionError::InvalidActionDigest
        );
        assert_eq!(
            transition(
                &pending(2),
                RunCommand::Claim {
                    now: i64::MAX,
                    lease_seconds: 1
                }
            )
            .unwrap_err(),
            TransitionError::TimestampOverflow
        );
    }
}
