//! 网卡枚举与候选地址筛选。
//!
//! 服务端绑定 0.0.0.0，所有网卡本来都在监听，所以这里筛选的只是
//! 「横幅和二维码里该显示哪个地址」。挑错的话手机就连不上。

use std::net::Ipv4Addr;

use if_addrs::IfAddr;

#[derive(Clone)]
pub struct Candidate {
    pub iface: String,
    pub ip: Ipv4Addr,
}

impl Candidate {
    pub fn label(&self) -> String {
        format!("{}  {}", self.iface, self.ip)
    }
}

pub fn candidates(ignore: &[String]) -> Vec<Candidate> {
    let ifaces = match if_addrs::get_if_addrs() {
        Ok(v) => v,
        Err(e) => {
            eprintln!("枚举网卡失败：{e}");
            return Vec::new();
        }
    };

    let mut out: Vec<Candidate> = ifaces
        .into_iter()
        .filter_map(|iface| {
            let ip = match iface.addr {
                IfAddr::V4(v4) => v4.ip,
                IfAddr::V6(_) => return None,
            };
            if !is_usable(ip) {
                return None;
            }
            if ignore.iter().any(|p| iface.name.starts_with(p.as_str())) {
                return None;
            }
            Some(Candidate {
                iface: iface.name,
                ip,
            })
        })
        .collect();

    out.sort_by(|a, b| a.iface.cmp(&b.iface));
    out
}

/// 排掉回环、link-local、未指定地址，以及 Clash TUN 的 fake-ip 段。
fn is_usable(ip: Ipv4Addr) -> bool {
    if ip.is_loopback() || ip.is_link_local() || ip.is_unspecified() {
        return false;
    }
    let o = ip.octets();
    // 198.18.0.0/15：Clash 等工具常用的 fake-ip 段，本机地址会伪装成 198.18.0.1
    if o[0] == 198 && (o[1] == 18 || o[1] == 19) {
        return false;
    }
    true
}

#[cfg(test)]
mod tests {
    use super::is_usable;
    use std::net::Ipv4Addr;

    #[test]
    fn rejects_virtual_and_local() {
        assert!(!is_usable(Ipv4Addr::new(127, 0, 0, 1)));
        assert!(!is_usable(Ipv4Addr::new(169, 254, 1, 1)));
        assert!(!is_usable(Ipv4Addr::new(198, 18, 0, 1)));
        assert!(!is_usable(Ipv4Addr::new(198, 19, 5, 5)));
    }

    #[test]
    fn accepts_private_lans() {
        assert!(is_usable(Ipv4Addr::new(10, 120, 162, 65)));
        assert!(is_usable(Ipv4Addr::new(192, 168, 1, 5)));
        assert!(is_usable(Ipv4Addr::new(172, 16, 3, 9)));
    }

    #[test]
    fn keeps_public_addresses() {
        assert!(is_usable(Ipv4Addr::new(203, 0, 113, 7)));
    }
}
