use std::sync::Arc;
use std::time::Duration;

use ferry_core::{Config, NetStatus, Nearby, NearbyListener, Offer, Peer, SpeedResult, TransferResult, Visibility};

struct L;

impl NearbyListener for L {
    fn peers_changed(&self, peers: Vec<Peer>) {
        for p in peers {
            println!("PEER id={} name={} os={} trusted={}", p.id, p.name, p.os, p.trusted);
        }
    }
    fn offer(&self, offer: Offer) {
        println!("OFFER id={} from={} names={:?}", offer.id, offer.from_name, offer.names);
    }
    fn receiving(&self, offer: Offer) {
        println!("RECEIVING transfer={} from={} names={:?}", offer.transfer, offer.from_name, offer.names);
    }
    fn progress(&self, transfer: u64, done: u64, total: u64) {
        println!("PROGRESS transfer={} {} / {}", transfer, done, total);
    }
    fn finished(&self, transfer: u64, result: TransferResult) {
        println!("FINISHED transfer={} ok={} cancelled={} error={:?} paths={:?}", transfer, result.ok, result.cancelled, result.error, result.paths);
    }
    fn pairing_code(&self, peer: String, code: String) {
        println!("PAIRING peer={} code={}", peer, code);
    }
    fn paired(&self, peer: String, ok: bool) {
        println!("PAIRED peer={} ok={}", peer, ok);
    }
    fn visibility_changed(&self, visibility: Visibility) {
        println!("VIS {:?}", visibility);
    }
    fn speed_measured(&self, peer: String, result: SpeedResult) {
        println!("SPEED peer={} ok={}", peer, result.ok);
    }
    fn status(&self, status: NetStatus) {
        println!("STATUS {:?}", status);
    }
}

fn main() {
    let args: Vec<String> = std::env::args().collect();
    let mode = args.get(1).map(|s| s.as_str()).unwrap_or("list");
    let state_dir = std::env::temp_dir().join("ferry_pc_probe_state");
    let inbox = std::env::temp_dir().join("ferry_pc_probe_inbox");
    std::fs::create_dir_all(&state_dir).ok();
    std::fs::create_dir_all(&inbox).ok();
    let cfg = Config {
        name: "PC-PROBE".into(),
        os: "windows".into(),
        state_dir: state_dir.to_string_lossy().into_owned(),
        inbox: inbox.to_string_lossy().into_owned(),
        auto_accept_trusted: true,
        port: 0,
        discovery: true,
        everyone_minutes: 0,
        local_only: false,
    };
    let nearby = match Nearby::start(cfg, Arc::new(L)) {
        Ok(n) => n,
        Err(e) => {
            println!("START FAILED: {e}");
            return;
        }
    };
    println!("STARTED id={} port={}", nearby.id(), nearby.port());
    nearby.set_visibility(Visibility::Everyone);
    std::thread::sleep(Duration::from_millis(2500));
    match mode {
        "send" => {
            let peer = args.get(2).cloned().unwrap_or_default();
            let paths: Vec<String> = args.iter().skip(3).cloned().collect();
            match nearby.send(peer.clone(), paths.clone()) {
                Ok(tid) => println!("SEND STARTED tid={} to={} paths={:?}", tid, peer, paths),
                Err(e) => println!("SEND ERROR: {e}"),
            }
            std::thread::sleep(Duration::from_secs(25));
        }
        "sendaddr" => {
            let addr = args.get(2).cloned().unwrap_or_default();
            let paths: Vec<String> = args.iter().skip(3).cloned().collect();
            match nearby.send_to_address(addr.clone(), paths.clone()) {
                Ok(tid) => println!("SEND ADDR STARTED tid={} to={} paths={:?}", tid, addr, paths),
                Err(e) => println!("SEND ADDR ERROR: {e}"),
            }
            std::thread::sleep(Duration::from_secs(25));
        }
        _ => {
            println!("PEERS {:?}", nearby.peers().iter().map(|p| (p.id.clone(), p.name.clone(), p.os.clone())).collect::<Vec<_>>());
            std::thread::sleep(Duration::from_secs(2));
        }
    }
    println!("DONE");
}