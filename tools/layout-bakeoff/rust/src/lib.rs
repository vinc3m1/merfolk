// Shared I/O for the Rust runners. Graph JSON in, result JSON out (same shape as the JS runners).
use serde_json::{json, Value};
use std::time::Instant;

pub const NODE_SEP: f64 = 50.0;
pub const RANK_SEP: f64 = 50.0;
pub const PAD: f64 = 20.0;

pub struct Node {
    pub w: f64,
    pub h: f64,
    pub parent: i64,
    pub group: bool,
}
pub struct Graph {
    pub name: String,
    pub dir: String,
    pub nodes: Vec<Node>,
    pub edges: Vec<(usize, usize)>,
}

pub fn read(path: &str) -> Graph {
    let v: Value = serde_json::from_str(&std::fs::read_to_string(path).unwrap()).unwrap();
    let nodes = v["nodes"]
        .as_array()
        .unwrap()
        .iter()
        .map(|n| Node {
            w: n["w"].as_f64().unwrap(),
            h: n["h"].as_f64().unwrap(),
            parent: n["parent"].as_i64().unwrap(),
            group: n["group"].as_bool().unwrap(),
        })
        .collect();
    let edges = v["edges"]
        .as_array()
        .unwrap()
        .iter()
        .map(|e| (e[0].as_u64().unwrap() as usize, e[1].as_u64().unwrap() as usize))
        .collect();
    Graph { name: v["name"].as_str().unwrap().to_string(), dir: v["dir"].as_str().unwrap().to_string(), nodes, edges }
}

pub struct Layout {
    pub width: f64,
    pub height: f64,
    pub nodes: Vec<[f64; 4]>, // centre x, centre y, w, h
    pub edges: Vec<Vec<[f64; 2]>>,
    pub routes: Option<Vec<Vec<f64>>>,
}

// Runs `f` once untimed (its output is kept), then `reps` timed runs, with a 20 s budget.
pub fn run<F: Fn(&Graph) -> Result<Layout, String>>(engine: &str, out_dir: &str, reps: usize, inputs: &[String], f: F) {
    std::fs::create_dir_all(out_dir).unwrap();
    std::panic::set_hook(Box::new(|_| {}));
    for path in inputs {
        let g = read(path);
        let mut res = json!({"engine": engine, "name": g.name, "ok": false, "ms": []});
        let mut times = vec![];
        let mut first: Option<Layout> = None;
        let mut err: Option<String> = None;
        let mut spent = 0.0;
        for r in 0..=reps {
            let t0 = Instant::now();
            let out = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| f(&g)));
            let ms = t0.elapsed().as_secs_f64() * 1000.0;
            match out {
                Ok(Ok(l)) => {
                    if r == 0 {
                        first = Some(l)
                    } else {
                        times.push(ms)
                    }
                }
                Ok(Err(e)) => {
                    err = Some(format!("Err: {e}"));
                    break;
                }
                Err(p) => {
                    let msg = p.downcast_ref::<String>().cloned().or_else(|| p.downcast_ref::<&str>().map(|s| s.to_string())).unwrap_or_default();
                    err = Some(format!("panic: {msg}"));
                    break;
                }
            }
            spent += ms;
            if spent > 20000.0 && r >= 1 {
                break;
            }
        }
        res["ms"] = json!(times);
        if let (None, Some(l)) = (&err, first) {
            res["ok"] = json!(true);
            res["width"] = json!(l.width);
            res["height"] = json!(l.height);
            res["nodes"] = json!(l.nodes.iter().map(|b| b.to_vec()).collect::<Vec<_>>());
            let edges: Vec<Value> = l
                .edges
                .iter()
                .enumerate()
                .map(|(i, pts)| {
                    let mut e = json!({"pts": pts.iter().map(|p| p.to_vec()).collect::<Vec<_>>()});
                    if let Some(r) = &l.routes {
                        e["route"] = json!(r[i]);
                    }
                    e
                })
                .collect();
            res["edges"] = json!(edges);
        } else {
            res["error"] = json!(err);
        }
        // serde_json writes NaN/inf as null; the metrics treat null as non-finite.
        std::fs::write(format!("{out_dir}/{}.json", g.name), serde_json::to_string(&res).unwrap()).unwrap();
    }
}
