//! How the devices of one passkey find each other, with nothing but the passkey.
//!
//! A device that has the list publishes its rocky contact to a pkarr relay, the
//! lookup service rocky uses as well. Where the record is and how it is
//! encrypted follow from the person key of the passkey's identity. The passkey
//! yields it, every device with the list knows it, and rocky shows it to nobody
//! else. Knowing it is not enough to link: that takes the identity's signature.
use blake3::derive_key;
use chacha20poly1305::{
    ChaCha20Poly1305, Nonce,
    aead::{Aead, KeyInit, Payload},
};
use data_encoding::BASE64URL_NOPAD;
use iroh_dns::pkarr::SignedPacket;
use rocky_iroh::{
    Options,
    iroh::{SecretKey, address_lookup::{Error as AddressLookupError, N0_DNS_PKARR_RELAY_PROD, PkarrError, PkarrRelayClient}},
};
use rocky_sdk::PersonId;
use std::time::{Duration, SystemTime};

type Failure = Box<dyn std::error::Error + Send + Sync>;

/// Records of one passkey. A device always writes to the same one, so devices
/// rarely share one; if they do, the last one that is open wins.
const SLOTS: u8 = 8;
/// A record older than this is from a device that is not open anymore.
const FRESH: Duration = Duration::from_secs(15 * 60);
/// When an open device writes its record again although nothing changed.
pub const REFRESH: Duration = Duration::from_secs(5 * 60);
const REQUEST: Duration = Duration::from_secs(10);

const NAME: &str = "_shopme";
const TTL: u32 = 30;
/// A TXT string holds at most 255 bytes, the index in front included.
const CHUNK: usize = 240;
const NONCE: usize = 12;
/// Far above a contact, which has about 600 bytes.
const MAX_CONTACT: usize = 16 * 1024;

/// Finds and opens the records of one passkey.
#[derive(Clone)]
pub struct RendezvousKey([u8; 32]);

impl RendezvousKey {
    pub fn of(person: PersonId) -> Self {
        Self(derive_key("at.quickme.shopme 2026-12-25 rendezvous", person.key().as_bytes()))
    }

    /// The key that signs the record; its public half is the address.
    fn slot(&self, slot: u8) -> SecretKey {
        let mut material = self.0.to_vec();
        material.push(slot);
        SecretKey::from_bytes(&derive_key("at.quickme.shopme 2026-12-25 rendezvous slot", &material))
    }

    fn cipher(&self) -> ChaCha20Poly1305 {
        let key = derive_key("at.quickme.shopme 2026-12-25 rendezvous seal", &self.0);
        ChaCha20Poly1305::new(&key.into())
    }

    fn seal(&self, slot: u8, contact: &str) -> Result<SignedPacket, Failure> {
        let signer = self.slot(slot);
        let nonce: [u8; NONCE] = rand::random();
        let sealed = self
            .cipher()
            .encrypt(
                &Nonce::from(nonce),
                Payload {
                    msg: &miniz_oxide::deflate::compress_to_vec(&unpack(contact)?, 9),
                    aad: signer.public().as_bytes(),
                },
            )
            .map_err(|_| "the contact can't be encrypted")?;
        let text = BASE64URL_NOPAD.encode(&[&nonce[..], &sealed].concat());
        let chunks = text
            .as_bytes()
            .chunks(CHUNK)
            .enumerate()
            .map(|(index, chunk)| format!("{index}={}", String::from_utf8_lossy(chunk)));
        Ok(SignedPacket::from_txt_strings(&signer, NAME, chunks, TTL)?)
    }

    /// The contact in `packet`, unless another key wrote it.
    fn open(&self, slot: u8, packet: &SignedPacket) -> Option<String> {
        let address = self.slot(slot).public();
        if packet.public_key() != address {
            return None;
        }
        let mut chunks = packet
            .txt_records(NAME)
            .iter()
            .filter_map(|chunk| {
                let (index, text) = chunk.split_once('=')?;
                Some((index.parse::<usize>().ok()?, text.to_owned()))
            })
            .collect::<Vec<_>>();
        chunks.sort();
        let text = chunks.into_iter().map(|(_, text)| text).collect::<String>();
        let bytes = BASE64URL_NOPAD.decode(text.as_bytes()).ok()?;
        let (nonce, sealed) = bytes.split_first_chunk::<NONCE>()?;
        let packed = self
            .cipher()
            .decrypt(&Nonce::from(*nonce), Payload { msg: sealed, aad: address.as_bytes() })
            .ok()?;
        let contact = miniz_oxide::inflate::decompress_to_vec_with_limit(&packed, MAX_CONTACT).ok()?;
        Some(pack(&contact))
    }

    /// Publishes this device's `contact`, unless its record is still good.
    pub async fn announce(&self, device: &[u8], contact: &str) -> Result<(), Failure> {
        let slot = blake3::hash(device).as_bytes()[0] % SLOTS;
        let relay = relay().await?;
        // An error is most likely the answer that there is no record yet.
        if let Ok(Ok(packet)) = timeout(relay.resolve(self.slot(slot).public())).await
            && age(&packet) < REFRESH
            && self.open(slot, &packet).as_deref() == Some(contact)
        {
            return Ok(());
        }
        timeout(relay.publish(&self.seal(slot, contact)?)).await??;
        Ok(())
    }

    /// The contacts of the devices that are open now, the newest first. Fails
    /// if there are none and the lookup service could not be asked.
    pub async fn contacts(&self) -> Result<Vec<String>, Failure> {
        let relay = relay().await?;
        let mut lookups = tokio::task::JoinSet::new();
        for slot in 0..SLOTS {
            let (key, relay) = (self.clone(), relay.clone());
            lookups.spawn(async move {
                let packet = match timeout(relay.resolve(key.slot(slot).public())).await {
                    Ok(Ok(packet)) => packet,
                    Ok(Err(error)) if absent(&error) => return Ok(None),
                    Ok(Err(error)) => return Err(format!("{error:#}")),
                    Err(_) => return Err("the lookup service did not answer".into()),
                };
                let age = age(&packet);
                Ok((age < FRESH).then(|| key.open(slot, &packet)).flatten().map(|it| (age, it)))
            });
        }
        let (mut found, mut failed) = (Vec::new(), None);
        for lookup in lookups.join_all().await {
            match lookup {
                Ok(contact) => found.extend(contact),
                Err(error) => failed = Some(error),
            }
        }
        if let (true, Some(error)) = (found.is_empty(), failed) {
            return Err(error.into());
        }
        found.sort();
        Ok(found.into_iter().map(|(_, contact)| contact).collect())
    }
}

/// Whether the lookup service answered that there is no record.
fn absent(error: &AddressLookupError) -> bool {
    let mut cause: Option<&(dyn std::error::Error + 'static)> = Some(error);
    while let Some(error) = cause {
        let pkarr = error.downcast_ref::<PkarrError>().or_else(|| {
            error.downcast_ref::<n0_error::AnyError>()?.downcast_ref::<PkarrError>()
        });
        if let Some(PkarrError::HttpRequest { status, .. }) = pkarr {
            return status.as_u16() == 404;
        }
        cause = error.source();
    }
    false
}

const CONTACT: &str = "rocky://peer/";

/// The bytes inside of a contact URI: base64 would hide from the compression
/// how repetitive they are.
fn unpack(contact: &str) -> Result<Vec<u8>, Failure> {
    let text = contact.strip_prefix(CONTACT).ok_or("not a contact of a device")?;
    Ok(BASE64URL_NOPAD.decode(text.as_bytes())?)
}

fn pack(bytes: &[u8]) -> String {
    format!("{CONTACT}{}", BASE64URL_NOPAD.encode(bytes))
}

/// Zero for a record from the future, as the clocks of two devices differ.
fn age(packet: &SignedPacket) -> Duration {
    let written = Duration::from_micros(packet.timestamp().as_micros());
    SystemTime::now()
        .duration_since(SystemTime::UNIX_EPOCH + written)
        .unwrap_or_default()
}

async fn timeout<T>(request: impl Future<Output = T>) -> Result<T, tokio::time::error::Elapsed> {
    tokio::time::timeout(REQUEST, request).await
}

/// A new client each time: phones change their network, and with it the DNS
/// servers. The endpoint only lends its settings and never connects anywhere.
async fn relay() -> Result<PkarrRelayClient, Failure> {
    let endpoint = Options::isolated("127.0.0.1:0").client().await?.endpoint();
    let relay = PkarrRelayClient::new(
        N0_DNS_PKARR_RELAY_PROD.parse()?,
        endpoint.tls_config().clone(),
        endpoint.dns_resolver()?.clone(),
    );
    endpoint.close().await;
    Ok(relay)
}

#[cfg(test)]
mod tests {
    use super::*;
    use data_encoding::HEXLOWER;
    use rocky_credentials::key_bytes::root_key;

    fn key_of(secret: u8) -> RendezvousKey {
        RendezvousKey::of(PersonId::of(&root_key([secret; 32]).identity()).unwrap())
    }

    /// As long as a real one, and as repetitive.
    fn contact() -> String {
        let key = HEXLOWER.encode(blake3::hash(b"a made-up key").as_bytes());
        let bytes = format!(
            r#"{{"v":1,"publisher":"{key}","database":{{"publisher":"{key}","scope":{{"mesh":{:?},"app":{:?}}}}},"node":"{}","routes":["iroh:{}?relay=https://euw1-1.relay.n0.iroh.link./&direct=192.168.1.20:51234"],"issuer":true}}"#,
            [201; 16],
            [87; 16],
            key.chars().rev().collect::<String>(),
            key.to_uppercase(),
        );
        pack(bytes.as_bytes())
    }

    #[test]
    fn only_the_same_passkey_opens_a_record() {
        let key = key_of(1);
        let packet = key.seal(3, &contact()).unwrap();
        assert_eq!(key.open(3, &packet), Some(contact()));
        assert_eq!(key.open(4, &packet), None);
        assert_eq!(key_of(2).open(3, &packet), None);
    }

    #[test]
    fn a_record_looks_different_every_time() {
        let key = key_of(1);
        let packet = key.seal(0, &contact()).unwrap();
        assert_ne!(packet.all_txt_records(), key.seal(0, &contact()).unwrap().all_txt_records());
    }
}
