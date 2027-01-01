use rustls::client::danger::{HandshakeSignatureValid, ServerCertVerified, ServerCertVerifier};
use rustls::pki_types::{CertificateDer, ServerName, UnixTime};
use rustls::{DigitallySignedStruct, Error as TlsError, SignatureScheme};
use std::collections::BTreeMap;
use std::sync::Arc;
use std::time::Duration;

#[derive(Debug, Clone)]
pub struct HttpResponse {
    pub code: u16,
    pub body: String,
    pub cookies: Option<String>,
}

/// Accepts self-signed router/hotspot TLS certificates on local LANs.
#[derive(Debug)]
struct AcceptAnyCert;

impl ServerCertVerifier for AcceptAnyCert {
    fn verify_server_cert(
        &self,
        _end_entity: &CertificateDer<'_>,
        _intermediates: &[CertificateDer<'_>],
        _server_name: &ServerName<'_>,
        _ocsp_response: &[u8],
        _now: UnixTime,
    ) -> Result<ServerCertVerified, TlsError> {
        Ok(ServerCertVerified::assertion())
    }

    fn verify_tls12_signature(
        &self,
        _message: &[u8],
        _cert: &CertificateDer<'_>,
        _dss: &DigitallySignedStruct,
    ) -> Result<HandshakeSignatureValid, TlsError> {
        Ok(HandshakeSignatureValid::assertion())
    }

    fn verify_tls13_signature(
        &self,
        _message: &[u8],
        _cert: &CertificateDer<'_>,
        _dss: &DigitallySignedStruct,
    ) -> Result<HandshakeSignatureValid, TlsError> {
        Ok(HandshakeSignatureValid::assertion())
    }

    #[allow(deprecated)]
    fn supported_verify_schemes(&self) -> Vec<SignatureScheme> {
        rustls::crypto::ring::default_provider()
            .signature_verification_algorithms
            .supported_schemes()
    }
}

#[allow(deprecated)]
fn build_agent(timeout_ms: u64) -> ureq::Agent {
    let tls_cfg = rustls::ClientConfig::builder_with_provider(Arc::new(
        rustls::crypto::ring::default_provider(),
    ))
    .with_safe_default_protocol_versions()
    .expect("tls versions")
    .dangerous()
    .with_custom_certificate_verifier(Arc::new(AcceptAnyCert))
    .with_no_client_auth();

    ureq::AgentBuilder::new()
        .timeout(Duration::from_millis(timeout_ms))
        .redirects(0) // handled manually so Set-Cookie is merged across every redirect hop
        .tls_config(Arc::new(tls_cfg))
        .build()
}

pub fn get(url: &str, cookie: Option<&str>, timeout_ms: u64) -> Result<HttpResponse, String> {
    request("GET", url, None, None, cookie, timeout_ms)
}

pub fn post_form(
    url: &str,
    form_body: &str,
    cookie: Option<&str>,
    timeout_ms: u64,
) -> Result<HttpResponse, String> {
    request(
        "POST",
        url,
        Some("application/x-www-form-urlencoded"),
        Some(form_body),
        cookie,
        timeout_ms,
    )
}

pub fn post_json(
    url: &str,
    json_body: &str,
    cookie: Option<&str>,
    timeout_ms: u64,
) -> Result<HttpResponse, String> {
    request(
        "POST",
        url,
        Some("application/json"),
        Some(json_body),
        cookie,
        timeout_ms,
    )
}

pub fn request(
    method: &str,
    url: &str,
    content_type: Option<&str>,
    body: Option<&str>,
    cookie: Option<&str>,
    timeout_ms: u64,
) -> Result<HttpResponse, String> {
    let agent = build_agent(timeout_ms);
    let mut cur_url = url.to_string();
    let mut cur_method = method.to_string();
    let mut cur_type = content_type.map(|s| s.to_string());
    let mut cur_body = body.map(|s| s.to_string());
    let mut cur_cookie = cookie.map(|s| s.to_string());

    for _ in 0..6 {
        let mut req = agent.request(&cur_method, &cur_url);
        if let Some(c) = &cur_cookie {
            if !c.is_empty() {
                req = req.set("Cookie", c);
            }
        }
        if let Some(ct) = &cur_type {
            req = req.set("Content-Type", ct);
        }

        let resp_res = match &cur_body {
            Some(b) => req.send_string(b),
            None => req.call(),
        };

        let resp = match resp_res {
            Ok(r) => r,
            Err(ureq::Error::Status(_, r)) => r,
            Err(ureq::Error::Transport(t)) => return Err(t.to_string()),
        };

        let code = resp.status();
        let set_cookies: Vec<String> = resp.all("set-cookie").iter().map(|s| s.to_string()).collect();
        cur_cookie = merge_cookies(&set_cookies, cur_cookie.as_deref());

        if matches!(code, 301 | 302 | 303 | 307 | 308) {
            if let Some(loc) = resp.header("location") {
                cur_url = resolve_redirect(&cur_url, loc);
                if matches!(code, 301 | 302 | 303) {
                    cur_method = "GET".to_string();
                    cur_body = None;
                    cur_type = None;
                }
                continue;
            }
        }

        let body_text = resp.into_string().unwrap_or_default();
        return Ok(HttpResponse {
            code,
            body: body_text,
            cookies: cur_cookie,
        });
    }

    Ok(HttpResponse {
        code: 310,
        body: String::new(),
        cookies: cur_cookie,
    })
}

fn resolve_redirect(base: &str, location: &str) -> String {
    if location.starts_with("http://") || location.starts_with("https://") {
        return location.to_string();
    }
    // Extract scheme://host[:port]
    if let Some(scheme_end) = base.find("://") {
        let rest = &base[scheme_end + 3..];
        let origin = match rest.find('/') {
            Some(slash) => &base[..scheme_end + 3 + slash],
            None => base,
        };
        if location.starts_with('/') {
            return format!("{origin}{location}");
        }
        return format!("{origin}/{location}");
    }
    location.to_string()
}

fn merge_cookies(set_cookies: &[String], existing: Option<&str>) -> Option<String> {
    let mut jar: BTreeMap<String, String> = BTreeMap::new();
    if let Some(ex) = existing {
        for part in ex.split(';') {
            if let Some((k, v)) = part.split_once('=') {
                let k = k.trim();
                if !k.is_empty() {
                    jar.insert(k.to_string(), v.trim().to_string());
                }
            }
        }
    }
    for sc in set_cookies {
        let pair = sc.split(';').next().unwrap_or("").trim();
        if let Some((k, v)) = pair.split_once('=') {
            let k = k.trim();
            if !k.is_empty() {
                jar.insert(k.to_string(), v.trim().to_string());
            }
        }
    }
    if jar.is_empty() {
        None
    } else {
        Some(
            jar.into_iter()
                .map(|(k, v)| format!("{k}={v}"))
                .collect::<Vec<_>>()
                .join("; "),
        )
    }
}
