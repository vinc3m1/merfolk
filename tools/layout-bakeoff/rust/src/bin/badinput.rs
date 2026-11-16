// Feeds pele-rs compound_layout malformed inputs and reports panics / non-finite output.
use pele::layout::compound::{cnode, compound_layout, CEdge, CNode, Dir};
use pele::layout::layered::LayeredOptions;

fn e(s: usize, d: usize) -> CEdge {
    CEdge { src: s, dst: d, minlen: 1.0, label_w: 0.0, label_h: 0.0, route: vec![], label_x: 0.0, label_y: 0.0 }
}
fn leaf(w: f64, h: f64) -> CNode {
    let mut c = cnode(w, h);
    c.span = 20.0;
    c
}
fn group(parent: i64) -> CNode {
    let mut c = cnode(0.0, 0.0);
    c.is_group = true;
    c.parent = parent;
    c.pad_x = 20.0;
    c.pad_top = 20.0;
    c.pad_bottom = 20.0;
    c.span = f64::INFINITY;
    c
}
fn chain(n: usize) -> Vec<CEdge> {
    (1..n).map(|i| e(i - 1, i)).collect()
}

pub fn cases() -> Vec<(&'static str, Vec<CNode>, Vec<CEdge>)> {
    let mut v = vec![];
    let base = |w: f64| { let mut n: Vec<CNode> = (0..6).map(|_| leaf(100.0, 40.0)).collect(); n[2].w = w; n };
    v.push(("nan_width", base(f64::NAN), chain(6)));
    v.push(("inf_width", base(f64::INFINITY), chain(6)));
    v.push(("neg_width", base(-500.0), chain(6)));
    let mut many_nan: Vec<CNode> = (0..40).map(|i| leaf(if i % 3 == 0 { f64::NAN } else { 80.0 + i as f64 }, 40.0)).collect();
    many_nan[0].h = f64::NAN;
    let mut edges = chain(40);
    for i in 0..30 { edges.push(e(i, (i * 7 + 3) % 40)); }
    v.push(("many_nan_sizes", many_nan, edges));
    v.push(("edge_out_of_range", base(100.0), vec![e(0, 1), e(1, 99)]));
    let mut cyc = vec![group(1), group(0), leaf(80.0, 40.0), leaf(80.0, 40.0)];
    cyc[2].parent = 0; cyc[3].parent = 1;
    v.push(("parent_cycle", cyc, vec![e(2, 3)]));
    let mut nong = base(100.0); nong[3].parent = 1;
    v.push(("parent_not_group", nong, chain(6)));
    let mut eg = base(100.0); eg.push(group(-1));
    v.push(("empty_group_with_edges", eg, vec![e(0, 6), e(6, 1)]));
    let mut gc = vec![group(-1), leaf(80.0, 40.0), leaf(80.0, 40.0)];
    gc[1].parent = 0; gc[2].parent = 0;
    v.push(("edge_group_to_own_child", gc, vec![e(0, 1), e(2, 0)]));
    v.push(("zero_sizes", (0..6).map(|_| leaf(0.0, 0.0)).collect(), chain(6)));
    v.push(("self_loop", base(100.0), vec![e(0, 0), e(0, 1)]));
    v.push(("parallel_300", base(100.0), (0..300).map(|_| e(0, 1)).collect()));
    let mut deep = vec![group(-1)];
    for i in 1..200 { deep.push(group(i as i64 - 1)); }
    deep.push(leaf(80.0, 40.0)); deep[200].parent = 199;
    deep.push(leaf(80.0, 40.0));
    v.push(("nest_200_deep", deep, vec![e(200, 201)]));
    v.push(("no_nodes", vec![], vec![]));
    let mut huge = base(1e300); huge[1].h = 1e300;
    v.push(("huge_sizes", huge, chain(6)));
    v
}

fn main() {
    std::panic::set_hook(Box::new(|_| {}));
    let opt = LayeredOptions { node_sep: 50.0, edge_sep: 16.0, rank_sep: 50.0, port_sep: 20.0, head_room: 7.0, ..Default::default() };
    for (name, mut nodes, mut edges) in cases() {
        let t0 = std::time::Instant::now();
        let r = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| compound_layout(&mut nodes, &mut edges, Dir::TB, &opt)));
        let ms = t0.elapsed().as_secs_f64() * 1e3;
        match r {
            Ok(_) => {
                let bad = nodes.iter().filter(|c| !(c.x.is_finite() && c.y.is_finite() && c.w.is_finite() && c.h.is_finite())).count()
                    + edges.iter().filter(|e| e.route.iter().any(|v| !v.is_finite())).count();
                println!("{name}\tok\tnonfinite={bad}\t{ms:.1}ms");
            }
            Err(p) => {
                let msg = p.downcast_ref::<String>().cloned().or_else(|| p.downcast_ref::<&str>().map(|s| s.to_string())).unwrap_or_default();
                println!("{name}\tPANIC\t{}", msg.chars().take(120).collect::<String>());
            }
        }
    }
}
