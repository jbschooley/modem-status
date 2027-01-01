use crate::matcher::PlatformEnv;
use crate::model::ModemSnapshot;
use serde::{Deserialize, Serialize};
use std::collections::BTreeMap;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "UPPERCASE")]
pub enum FieldType {
    Text,
    Password,
    Number,
    Toggle,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct FieldMeta {
    pub key: String,
    pub label: String,
    pub default_value: String,
    pub field_type: FieldType,
    pub hint: String,
}

impl FieldMeta {
    pub fn new(
        key: &str,
        label: &str,
        default_value: &str,
        field_type: FieldType,
        hint: &str,
    ) -> Self {
        Self {
            key: key.to_string(),
            label: label.to_string(),
            default_value: default_value.to_string(),
            field_type,
            hint: hint.to_string(),
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ProviderMeta {
    pub id: String,
    pub name: String,
    pub summary: String,
    pub tested: bool,
    pub fields: Vec<FieldMeta>,
}

pub trait ModemProvider: Send + Sync {
    fn meta(&self) -> ProviderMeta;

    fn poll(
        &self,
        config: &BTreeMap<String, String>,
        env: &PlatformEnv,
        session: &mut BTreeMap<String, String>,
    ) -> Result<ModemSnapshot, String>;
}
