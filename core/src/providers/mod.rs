pub mod demo;
pub mod glinet;
pub mod host;
pub mod inseego;
pub mod ios_tethering;
pub mod netgear;
pub mod quectel_at;

use crate::provider::{ModemProvider, ProviderMeta};

pub fn all_metas() -> Vec<ProviderMeta> {
    vec![
        netgear::NetgearProvider.meta(),
        inseego::InseegoProvider.meta(),
        glinet::GlInetProvider.meta(),
        host::HostProvider.meta(),
        ios_tethering::IosTetheringProvider.meta(),
        quectel_at::QuectelAtProvider.meta(),
        demo::DemoProvider.meta(),
    ]
}

pub fn by_id(id: &str) -> Box<dyn ModemProvider> {
    match id {
        "netgear_aircard" => Box::new(netgear::NetgearProvider),
        "inseego_mifi" => Box::new(inseego::InseegoProvider),
        "glinet_rpc" => Box::new(glinet::GlInetProvider),
        "modem_status_host" => Box::new(host::HostProvider),
        "ios_tethering" => Box::new(ios_tethering::IosTetheringProvider),
        "quectel_usb" => Box::new(quectel_at::QuectelAtProvider),
        "demo" => Box::new(demo::DemoProvider),
        _ => Box::new(netgear::NetgearProvider),
    }
}
