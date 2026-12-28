use concord_common::{
    Address, FlowMeta, InboundInfo, InboundKind, Network, ProcessInfo, RouteState,
};
use concord_rules::{CompileEnv, MatchCtx, RouteProgram, RuleSetStore, Step, geo::GeoStore};
use std::sync::Arc;

// 使用实际规则引擎与 APK 的 Geo 文件。模拟系统返回的进程名，不访问网络。
fn main() {
    let geo = Arc::new(GeoStore::new("app/src/main/assets/geo"));
    let env = CompileEnv::new(geo.clone(), Arc::new(RuleSetStore::new()));
    let mut count = 0;
    let mut check = |file: String, cases: &[(&str, &str, &str)]| {
        let raw =
            std::fs::read_to_string(format!("app/build/routing/testDebugUnitTest/{file}.rules"))
                .unwrap();
        let program =
            RouteProgram::compile_lines(&raw.lines().collect(), &Default::default(), &env).unwrap();
        for &(pkg, host, expected) in cases {
            for network in [Network::Tcp, Network::Udp] {
                let meta = FlowMeta {
                    network,
                    inbound: InboundInfo::new(InboundKind::Tun),
                    src: "192.0.2.2:41000".parse().unwrap(),
                    dst: Address::new(host, 443),
                    dscp: 0,
                };
                let mut state = RouteState::seed(&meta.dst);
                let ctx = MatchCtx::new(&geo);
                let mut run = program.start();
                for _ in 0..8 {
                    match run.step(&meta, &state, &ctx) {
                        Step::NeedIp => state.ip_resolved = true,
                        Step::NeedProcess => {
                            state.process_looked_up = true;
                            state.process = (!pkg.is_empty()).then(|| {
                                Arc::new(ProcessInfo {
                                    name: pkg.into(),
                                    path: String::new(),
                                    uid: Some(10123),
                                })
                            });
                        }
                        Step::Candidate { target, rule } => {
                            assert_eq!(
                                target,
                                expected,
                                "{file} {network:?} {pkg} {host} rule {}",
                                rule.index()
                            );
                            count += 1;
                            break;
                        }
                        _ => panic!("no decision: {file} {pkg} {host}"),
                    }
                }
            }
        }
    };
    let red = "com.xingin.xhs";
    let unknown = "unknown.invalid";
    for id in 0..=2 {
        check(
            format!("apps{id}"),
            &[
                (red, "www.xiaohongshu.com", "LiteSelect"),
                (red, "override.invalid", "LiteSelect"),
                ("com.tencent.mm", "www.google.com", "REJECT"),
                ("com.spotify.music", "www.google.com", "DIRECT"),
                ("", "override.invalid", "REJECT"),
                ("", "blocked.invalid", "REJECT"),
            ],
        );
        check(format!("site{id}"), &[(red, "override.invalid", "REJECT")]);
    }
    for (id, cn, other) in [(1, "DIRECT", "Node-1"), (2, "Node-1", "DIRECT")] {
        check(
            format!("auto{id}"),
            &[
                ("", "route-check.cn", cn),
                ("com.tencent.mm", "www.youtube.com", other),
                ("com.spotify.music", "www.bilibili.com", cn),
                ("", "www.xiaohongshu.com", cn),
                ("", "www.google.com", other),
                ("", "223.5.5.5", cn),
                ("", "8.8.8.8", other),
                ("", "192.168.0.1", "DIRECT"),
                ("", "fd00::1", "DIRECT"),
                ("", unknown, other),
                ("", "blocked.invalid", "REJECT"),
            ],
        );
        let domestic = [
            "com.tencent.mm",
            "com.tencent.mobileqq",
            "com.tencent.qqmusic",
            "com.tencent.qqlive",
            "tv.danmaku.bili",
            "com.ss.android.ugc.aweme",
            "com.netease.cloudmusic",
            "com.baidu.netdisk",
            "com.youku.phone",
            "com.smile.gifmaker",
            "com.kingsoft.moffice_eng",
            "com.ss.android.lark",
        ];
        let foreign = [
            "org.telegram.messenger",
            "com.discord",
            "com.spotify.music",
            "com.netflix.mediaclient",
            "com.google.android.youtube",
            "com.google.android.apps.docs",
            "com.twitter.android",
            "com.instagram.android",
            "com.whatsapp",
            "com.valvesoftware.android.steam.community",
            "com.github.android",
            "com.zhiliaoapp.musically",
        ];
        for enabled in [true, false] {
            let cases = domestic
                .iter()
                .chain(&foreign)
                .map(|&pkg| {
                    (
                        pkg,
                        unknown,
                        if enabled && domestic.contains(&pkg) {
                            cn
                        } else {
                            other
                        },
                    )
                })
                .collect::<Vec<_>>();
            check(
                format!("{}{id}", if enabled { "auto" } else { "off" }),
                &cases,
            );
        }
        check(
            format!("profile{id}"),
            &[("", "www.bilibili.com", "LiteSelect")],
        );
    }
    check("mode1".into(), &[("com.tencent.mm", unknown, "LiteSelect")]);
    check("mode2".into(), &[(red, unknown, "DIRECT")]);
    assert_eq!(count, 286);
    println!("Concord route decisions passed: {count}");
}
