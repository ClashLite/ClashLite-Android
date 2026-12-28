use concord_config::{
    Capabilities, LoadOptions, Platform, ProxyParse, load_str, parse_proxy, share_link,
};
fn main() {
    let opts = LoadOptions {
        platform: Platform::Android,
        capabilities: Capabilities::full(),
        ..Default::default()
    };
    let raw = include_str!("../../app/src/test/resources/protocols.yaml");
    let combined = load_str(raw, &opts).unwrap();
    assert_eq!(combined.proxies.len(), 15);
    assert!(combined.quarantined.is_empty() && combined.refused_groups.is_empty());
    assert_eq!(combined.rule_providers.len(), 3);
    assert_eq!(combined.rules.len(), 26);
    let (nodes, rest) = raw.split_once("proxy-groups:").unwrap();
    let mut count = 0;
    for row in nodes.lines().skip(1) {
        let one = format!("proxies:\n{row}\nproxy-groups:{rest}");
        let p = load_str(&one, &opts).unwrap();
        assert_eq!(p.proxies.len(), 1);
        assert!(p.quarantined.is_empty() && p.refused_groups.is_empty());
        assert_eq!(p.rules.len(), 26);
        count += 1;
    }
    assert_eq!(count, 15);
    let links = include_str!("../../app/src/test/resources/links.txt");
    let mut accepted = 0;
    for line in links.lines() {
        let scheme = line.split_once(':').unwrap().0;
        let nodes = share_link::decode_link(line);
        if nodes.len() == 1
            && matches!(
                parse_proxy(&nodes[0], &opts.capabilities),
                Ok(ProxyParse::Ok(_))
            )
        {
            accepted += 1;
        } else {
            eprintln!("Rejected scheme {scheme}");
        }
    }
    println!(
        "Accepted {count} single-node profiles, 1 combined profile and {accepted} share links"
    );
    assert_eq!(accepted, 20);
}
