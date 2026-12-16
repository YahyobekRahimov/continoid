//! `continoid-rendezvous.toml`: the one settings file. Only secrets come from the environment.

use serde::Deserialize;
use std::collections::HashMap;

#[derive(Clone, Debug, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct Config {
    pub server: Server,
    #[serde(default)]
    pub limits: Limits,
    #[serde(default)]
    pub relays: Vec<Relay>,
}

#[derive(Clone, Debug, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct Server {
    /// Address the WebSocket and health endpoints listen on, for example `0.0.0.0:8080`.
    pub listen: String,
    /// Read the client address from `X-Real-IP` (set by the host nginx). Off when clients connect directly.
    #[serde(default)]
    pub trust_proxy: bool,
    /// Deployment name shown by `/v1/status` (`production`, `staging`, `local`).
    #[serde(default = "default_environment")]
    pub environment: String,
    /// The host name clients connect to (`connect.example.invalid`). A single-flight sign-in signs it, so a
    /// signature made for another service is refused. Unset: no single-flight sign-ins (the challenge only).
    #[serde(default)]
    pub public_host: Option<String>,
}

fn default_environment() -> String {
    "local".into()
}

#[derive(Clone, Debug, Deserialize)]
#[serde(deny_unknown_fields, default)]
pub struct Limits {
    pub max_ids: usize,
    pub sockets_per_node: usize,
    pub signals_per_minute: u32,
    pub grants_per_hour: u32,
    pub connections_per_ip: usize,
    pub max_connections: usize,
    /// Proof-of-work bits asked of every node (0 = off).
    pub pow_bits: u32,
    pub grant_lifetime_s: u64,
    /// How long a node's warm relay credentials last (it re-asks before then).
    pub warm_grant_lifetime_s: u64,
    pub auth_timeout_s: u64,
    /// Messages one connection may send a minute (signals have their own lower limit); past it they are dropped,
    /// and past twice it the connection closes. Every message takes the hub's one lock.
    pub messages_per_minute: u32,
    /// Session grants remembered for the other side's claim: in all (the oldest makes room), and per address group
    /// (an IPv4 address or an IPv6 /64; past it a grant is still given, just not remembered).
    pub max_pending: usize,
    pub pending_per_ip: usize,
    /// Connections that may hold one rendezvous ID (a pair is two nodes of at most three sockets each).
    pub sockets_per_rdv: usize,
}

impl Default for Limits {
    fn default() -> Self {
        Limits {
            max_ids: 64,
            sockets_per_node: 3,
            signals_per_minute: 120,
            grants_per_hour: 120,
            connections_per_ip: 32,
            max_connections: 20_000,
            pow_bits: 0,
            grant_lifetime_s: 7_200,
            warm_grant_lifetime_s: 43_200,
            auth_timeout_s: 10,
            messages_per_minute: 600,
            max_pending: 100_000,
            pending_per_ip: 1_000,
            sockets_per_rdv: 8,
        }
    }
}

#[derive(Clone, Debug, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct Relay {
    pub id: String,
    pub kind: String,
    /// The TURN endpoints sent to clients.
    pub urls: Vec<String>,
    /// coturn: the environment variable holding this relay's `static-auth-secret`.
    #[serde(default)]
    pub secret_env: String,
    /// `host:port` where the relay's STUN answers, for `welcome` (default: the first UDP TURN URL).
    #[serde(default)]
    pub stun: Option<String>,
    #[serde(default)]
    pub penalty_ms: u32,
    #[serde(default = "default_kbps")]
    pub max_kbps: u32,
    /// base64 SHA-256 of the relay's TLS public key, for `turns:` URLs.
    #[serde(default)]
    pub spki: Option<String>,
    #[serde(default = "yes")]
    pub enabled: bool,
}

impl Relay {
    /// `host:port` of the relay's STUN listener: `stun` if set, else the first UDP TURN URL.
    pub fn stun(&self) -> Option<String> {
        if let Some(stun) = self.stun.as_ref().filter(|s| !s.is_empty()) {
            return Some(stun.clone());
        }
        self.urls.iter().find_map(|u| {
            let rest = u.strip_prefix("turn:")?;
            let (hostport, query) = rest.split_once('?').unwrap_or((rest, ""));
            if !query.is_empty() && query != "transport=udp" {
                return None;
            }
            Some(if hostport.rsplit_once(':').is_some_and(|(h, _)| !h.ends_with(']') || h.starts_with('[')) && !hostport.ends_with(']') { hostport.to_string() } else { format!("{hostport}:3478") })
        })
    }
}

fn default_kbps() -> u32 {
    50_000
}

fn yes() -> bool {
    true
}

impl Config {
    pub fn parse(text: &str) -> Result<Config, String> {
        let config: Config = toml::from_str(text).map_err(|e| e.to_string())?;
        for relay in &config.relays {
            if relay.kind != "coturn" {
                return Err(format!("relay {}: kind {} is not supported", relay.id, relay.kind));
            }
            if relay.secret_env.is_empty() {
                return Err(format!("relay {}: no secret_env", relay.id));
            }
            if relay.urls.is_empty() {
                return Err(format!("relay {}: no urls", relay.id));
            }
        }
        Ok(config)
    }

    /// Each enabled coturn relay's secret, read from its environment variable. Relays without one are skipped.
    pub fn secrets(&self, env: impl Fn(&str) -> Option<String>) -> HashMap<String, Vec<u8>> {
        self.relays
            .iter()
            .filter(|r| r.enabled)
            .filter_map(|r| env(&r.secret_env).filter(|s| !s.is_empty()).map(|s| (r.id.clone(), s.into_bytes())))
            .collect()
    }

}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_example() {
        let config = Config::parse(include_str!("../../../server/rendezvous/continoid-rendezvous.toml")).unwrap();
        assert!(config.relays.is_empty());
        assert_eq!(config.limits.max_ids, 64);
        assert!(config.secrets(|_| None).is_empty());
        let local = Config::parse(include_str!("../../../server/local/continoid-rendezvous.local.toml")).unwrap();
        let secrets = local.secrets(|name| (name == "TURN_SECRET_LOCAL").then(|| "x".to_string()));
        assert_eq!(secrets.len(), 1);
    }

    #[test]
    fn validates_relay_kind_and_secret() {
        assert!(Config::parse("[server]\nlisten='x'\n[[relays]]\nid='a'\nkind='coturn'\nurls=['turn:a']\n").is_err(), "coturn needs secret_env");
        assert!(Config::parse("[server]\nlisten='x'\n[[relays]]\nid='a'\nkind='other'\nurls=['turn:a']\nsecret_env='A'\n").is_err());
    }

    #[test]
    fn stun_addresses() {
        let relay = |url: &str| Relay { id: "x".into(), kind: "coturn".into(), urls: vec![url.into()], secret_env: "X".into(), stun: None, penalty_ms: 0, max_kbps: 1, spki: None, enabled: true };
        assert_eq!(relay("turn:relay-sg.example.invalid:3478?transport=udp").stun().as_deref(), Some("relay-sg.example.invalid:3478"));
        assert_eq!(relay("turn:a").stun().as_deref(), Some("a:3478"));
        assert_eq!(relay("turns:a:5349?transport=tcp").stun(), None);
    }

    #[test]
    fn rejects_unknown() {
        assert!(Config::parse("[server]\nlisten='x'\nnope=1").is_err());
    }
}
