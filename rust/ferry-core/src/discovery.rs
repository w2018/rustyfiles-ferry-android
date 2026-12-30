//! Finding the other devices: every running rustyfiles advertises itself over mDNS / DNS-SD (the way printers and AirPlay do) as
//! `<device id>._rustyfiles._udp.local.` and browses for the others. No server, no account. The port is shared with the system's own
//! responder where there is one (mDNSResponder on macOS, Windows' own on Windows): the library binds 5353 with address reuse.

use std::collections::HashMap;
use std::net::IpAddr;
use std::sync::{Arc, mpsc, Mutex, Weak};
use std::time::Duration;

use mdns_sd::{ServiceDaemon, ServiceEvent, ServiceInfo};

use crate::{Inner, LinkKind};

pub const SERVICE: &str = "_rustyfiles._udp.local.";

/// What a peer's advertisement says.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Seen {
    pub id: String,
    pub name: String,
    pub os: String,
    pub proto: u32,
    /// "trusted" or "everyone".
    pub vis: String,
    pub addrs: Vec<IpAddr>,
    pub port: u16,
    /// Its network link, as its app said (`link=wifi:866`).
    pub link_kind: LinkKind,
    pub link_mbps: u32,
}

/// 熄屏空闲（停止 browse）时的广播刷新周期：120 秒重新发送一次 unsolicited 响应，维持对端 mDNS 缓存。
const IDLE_ADVERTISE_SECS: u64 = 120;

#[derive(Clone, Debug)]
struct AdParams {
    id: String,
    name: String,
    os: String,
    port: u16,
    vis: String,
    link: Option<String>,
}

pub struct Discovery {
    daemon: ServiceDaemon,
    /// (fullname, fingerprint of what was announced): the same advertisement is not registered again.
    registered: Mutex<Option<(String, String)>>,
    /// 最近一次广播参数，供熄屏空闲时周期重发。
    last_ad: Arc<Mutex<Option<AdParams>>>,
    /// 当前是否在 browse（熄屏/后台暂停）。
    browsing: Mutex<bool>,
    /// 熄屏周期广播线程的停止信号。
    idle_stop: Mutex<Option<mpsc::Sender<()>>>,
}

impl Discovery {
    /// Starts browsing; what is found goes to `inner` (`peer_seen` / `peer_gone`) from a thread of its own.
    pub fn start(inner: Weak<Inner>) -> anyhow::Result<Discovery> {
        let daemon = ServiceDaemon::new()?;
        let rx = daemon.browse(SERVICE)?;
        listen(rx, inner)?;
        Ok(Discovery {
            daemon,
            registered: Mutex::new(None),
            last_ad: Arc::new(Mutex::new(None)),
            browsing: Mutex::new(true),
            idle_stop: Mutex::new(None),
        })
    }

    /// Browses anew: the network is asked again at once (the daemon otherwise asks again only now and then). The thread of the
    /// earlier browse ends with it.
    pub fn browse_again(&self, inner: Weak<Inner>) -> anyhow::Result<()> {
        let mut browsing = self.browsing.lock().unwrap_or_else(|e| e.into_inner());
        if !*browsing {
            // 熄屏/空闲暂停 browse 时不主动搜索；只重发一次当前广播
            let _ = self.refresh_advertise();
            return Ok(());
        }
        let _ = self.daemon.stop_browse(SERVICE);
        let rx = self.daemon.browse(SERVICE)?;
        listen(rx, inner)?;
        *browsing = true;
        Ok(())
    }

    /// 亮屏时恢复 mDNS browse；熄屏/后台时停止 browse，仅保留已注册广播，并每 120 秒重发一次。
    pub fn set_browsing(&self, on: bool, inner: Weak<Inner>) -> anyhow::Result<()> {
        let mut browsing = self.browsing.lock().unwrap_or_else(|e| e.into_inner());
        if *browsing == on {
            return Ok(());
        }
        if on {
            let rx = self.daemon.browse(SERVICE)?;
            listen(rx, inner)?;
            *browsing = true;
            let _ = self.daemon.set_ip_check_interval(mdns_sd::IP_CHECK_INTERVAL_IN_SECS_DEFAULT);
            self.stop_idle_advertiser();
        } else {
            let _ = self.daemon.stop_browse(SERVICE);
            *browsing = false;
            // 熄屏后不需要 5 秒一次的 IP 变化轮询；改为 60 秒（设为 0 会让 mdns-sd 定时器立即重复触发）
            let _ = self.daemon.set_ip_check_interval(60);
            self.start_idle_advertiser(inner);
        }
        Ok(())
    }

    fn stop_idle_advertiser(&self) {
        let sender = self.idle_stop.lock().unwrap_or_else(|e| e.into_inner()).take();
        if let Some(tx) = sender {
            let _ = tx.send(());
        }
    }

    fn start_idle_advertiser(&self, inner: Weak<Inner>) {
        self.stop_idle_advertiser();
        let (tx, rx) = mpsc::channel::<()>();
        *self.idle_stop.lock().unwrap_or_else(|e| e.into_inner()) = Some(tx);
        let daemon = self.daemon.clone();
        let last_ad = self.last_ad.clone();
        let _ = std::thread::Builder::new().name("rf-idle-advertise".into()).spawn(move || {
            loop {
                match rx.recv_timeout(Duration::from_secs(IDLE_ADVERTISE_SECS)) {
                    Err(mpsc::RecvTimeoutError::Timeout) => {
                        if inner.upgrade().is_none() {
                            break;
                        }
                        if let Some(params) = last_ad.lock().unwrap_or_else(|e| e.into_inner()).clone() {
                            if let Ok(info) = build_info(&params) {
                                let _ = daemon.register(info);
                            }
                        }
                    }
                    _ => break,
                }
            }
        });
    }

    fn refresh_advertise(&self) -> anyhow::Result<()> {
        let Some(params) = self.last_ad.lock().unwrap_or_else(|e| e.into_inner()).clone() else {
            return Ok(());
        };
        let info = build_info(&params)?;
        self.daemon.register(info)?;
        Ok(())
    }

    /// Advertises this device (or stops, with `vis` None). An earlier advertisement is updated in place: unregistering it first sent
    /// a goodbye that the other devices act on a second later (RFC 6762's one-second grace), after the new announcement had arrived,
    /// and they dropped this device from their lists at every refresh and every change of visibility (seen on Windows and Mac).
    pub fn advertise(&self, id: &str, name: &str, os: &str, port: u16, vis: Option<&str>, link: Option<&str>) -> anyhow::Result<()> {
        let mut reg = self.registered.lock().unwrap_or_else(|e| e.into_inner());
        let Some(vis) = vis else {
            *self.last_ad.lock().unwrap_or_else(|e| e.into_inner()) = None;
            if let Some((full, _)) = reg.take() {
                if let Ok(rx) = self.daemon.unregister(&full) {
                    let _ = rx.recv_timeout(std::time::Duration::from_millis(300));
                }
            }
            return Ok(());
        };
        let params = AdParams {
            id: id.to_string(),
            name: name.to_string(),
            os: os.to_string(),
            port,
            vis: vis.to_string(),
            link: link.map(str::to_string),
        };
        let info = build_info(&params)?;
        let full = info.get_fullname().to_string();
        // Registering the very same advertisement again makes the daemon probe and announce anew — on a fast restart the old
        // responder may still answer and the new one is renamed (`<id> (2)`, `<id> (3)`…), leaving peers with half-filled
        // records (no address / port 0). Nothing changed, nothing to send.
        let fingerprint = format!("{vis}|{port}|{name}|{os}|{link:?}");
        *self.last_ad.lock().unwrap_or_else(|e| e.into_inner()) = Some(params);
        if let Some((was_full, was_fp)) = reg.as_ref()
            && *was_full == full
            && *was_fp == fingerprint
        {
            return Ok(());
        }
        self.daemon.register(info.enable_addr_auto())?;
        *reg = Some((full, fingerprint));
        Ok(())
    }

    pub fn shutdown(&self) {
        self.stop_idle_advertiser();
        let _ = self.advertise("", "", "", 0, None, None);
        let _ = self.daemon.shutdown();
    }
}

fn build_info(p: &AdParams) -> anyhow::Result<ServiceInfo> {
    let mut props = HashMap::new();
    props.insert("id".to_string(), p.id.clone());
    props.insert("name".to_string(), p.name.clone());
    props.insert("os".to_string(), p.os.clone());
    props.insert("proto".to_string(), crate::proto::PROTOCOL.to_string());
    props.insert("vis".to_string(), p.vis.clone());
    if let Some(link) = &p.link {
        props.insert("link".to_string(), link.clone());
    }
    Ok(ServiceInfo::new(SERVICE, &p.id, &format!("{}.local.", p.id), "", p.port, props)?.enable_addr_auto())
}

fn listen(rx: mdns_sd::Receiver<ServiceEvent>, inner: Weak<Inner>) -> anyhow::Result<()> {
    std::thread::Builder::new().name("rf-nearby-mdns".into()).spawn(move || {
        while let Ok(event) = rx.recv() {
            let Some(inner) = inner.upgrade() else { break };
            match event {
                ServiceEvent::ServiceResolved(info) => {
                    if let Some(seen) = parse(&info) {
                        inner.peer_seen(seen);
                    }
                }
                ServiceEvent::ServiceRemoved(_, fullname) => {
                    let id = fullname.split('.').next().unwrap_or_default().to_string();
                    inner.peer_gone(&id);
                }
                ServiceEvent::SearchStopped(_) => break,
                _ => {}
            }
        }
    })?;
    Ok(())
}

/// `wifi:866` -> (Wi-Fi, 866 Mbit/s); anything odd is unknown.
pub fn parse_link(s: &str) -> (LinkKind, u32) {
    let (kind, mbps) = s.split_once(':').unwrap_or((s, "0"));
    let kind = match kind {
        "wifi" => LinkKind::Wifi,
        "ethernet" => LinkKind::Ethernet,
        "other" => LinkKind::Other,
        _ => return (LinkKind::Unknown, 0),
    };
    (kind, mbps.parse().unwrap_or(0))
}

/// The TXT value for a link; none when it is not known.
pub fn link_text(kind: LinkKind, mbps: u32) -> Option<String> {
    let k = match kind {
        LinkKind::Wifi => "wifi",
        LinkKind::Ethernet => "ethernet",
        LinkKind::Other => "other",
        LinkKind::Unknown => return None,
    };
    (mbps > 0).then(|| format!("{k}:{mbps}"))
}

fn parse(info: &ServiceInfo) -> Option<Seen> {
    let get = |k: &str| info.get_property_val_str(k).map(str::to_string);
    let id = get("id")?;
    let link = get("link").map(|l| parse_link(&l)).unwrap_or_default();
    Some(Seen {
        name: get("name").unwrap_or_else(|| id.clone()),
        os: get("os").unwrap_or_default(),
        proto: get("proto").and_then(|p| p.parse().ok()).unwrap_or(0),
        vis: get("vis").unwrap_or_else(|| "everyone".into()),
        link_kind: link.0,
        link_mbps: link.1,
        addrs: info.get_addresses().iter().copied().collect(),
        port: info.get_port(),
        id,
    })
}
