use crate::matcher::{select_candidates, PlatformEnv};
use crate::model::ModemSnapshot;
use crate::profile::Profile;
use crate::providers;
use serde::{Deserialize, Serialize};
use std::collections::BTreeMap;

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PollOutcome {
    pub profile_id: Option<String>,
    pub profile_name: Option<String>,
    pub env_summary: String,
    pub snapshot: ModemSnapshot,
}

/// Stateful polling engine shared across Android, macOS, and Windows.
#[derive(Default)]
pub struct ModemEngine {
    sessions: BTreeMap<String, BTreeMap<String, String>>,
    last_working_profile_id: Option<String>,
}

impl ModemEngine {
    pub fn new() -> Self {
        Self::default()
    }

    pub fn poll_profile(&mut self, profile: &Profile, env: &PlatformEnv) -> ModemSnapshot {
        let provider = providers::by_id(&profile.provider_id);
        let session = self.sessions.entry(profile.id.clone()).or_default();
        match provider.poll(&profile.config, env, session) {
            Ok(snap) => snap,
            Err(err) => ModemSnapshot::error(
                if profile.name.is_empty() {
                    provider.meta().name
                } else {
                    profile.name.clone()
                },
                err,
            ),
        }
    }

    pub fn poll_best(&mut self, profiles: &[Profile], env: &PlatformEnv) -> PollOutcome {
        let env_summary = env.summary();
        let candidates = select_candidates(profiles, env);
        if candidates.is_empty() {
            return PollOutcome {
                profile_id: None,
                profile_name: None,
                env_summary,
                snapshot: ModemSnapshot::error("Modem Status", "Idle (no matching profile)"),
            };
        }

        let mut ordered: Vec<&Profile> = candidates;
        if let Some(last_id) = &self.last_working_profile_id {
            if ordered.len() > 1 {
                if let Some(pos) = ordered.iter().position(|p| &p.id == last_id) {
                    let p = ordered.remove(pos);
                    ordered.insert(0, p);
                }
            }
        }

        let mut best: Option<(Profile, ModemSnapshot)> = None;
        for prof in ordered {
            let snap = self.poll_profile(prof, env);
            if snap.error.is_none() {
                self.last_working_profile_id = Some(prof.id.clone());
                return PollOutcome {
                    profile_id: Some(prof.id.clone()),
                    profile_name: Some(prof.name.clone()),
                    env_summary,
                    snapshot: snap,
                };
            }
            if best.is_none() {
                best = Some((prof.clone(), snap));
            }
        }

        let (used, snap) = best.unwrap();
        PollOutcome {
            profile_id: Some(used.id),
            profile_name: Some(used.name),
            env_summary,
            snapshot: snap,
        }
    }
}
