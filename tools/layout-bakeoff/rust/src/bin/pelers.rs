// pele-rs compound_layout runner. Usage: pelers <outdir> <reps> <input.json>...
use bakeoff::*;
use pele::layout::compound::{cnode, compound_layout, direction, CEdge};
use pele::layout::layered::LayeredOptions;

fn main() {
    let args: Vec<String> = std::env::args().collect();
    run("pele-rs", &args[1], args[2].parse().unwrap(), &args[3..], |g| {
        let sideways = g.dir == "LR" || g.dir == "RL";
        let mut nodes: Vec<_> = g
            .nodes
            .iter()
            .enumerate()
            .map(|(i, n)| {
                let mut c = cnode(n.w, n.h);
                c.parent = n.parent;
                c.seq = i as f64;
                if n.group {
                    c.is_group = true;
                    c.pad_x = PAD;
                    c.pad_top = PAD;
                    c.pad_bottom = PAD;
                    c.span = f64::INFINITY;
                } else {
                    c.span = ((if sideways { n.h } else { n.w }) - 24.0).max(0.0);
                }
                c
            })
            .collect();
        let mut edges: Vec<CEdge> = g
            .edges
            .iter()
            .map(|&(s, d)| CEdge { src: s, dst: d, minlen: 1.0, label_w: 0.0, label_h: 0.0, route: vec![], label_x: 0.0, label_y: 0.0 })
            .collect();
        let opt = LayeredOptions { node_sep: NODE_SEP, edge_sep: 16.0, rank_sep: RANK_SEP, port_sep: 20.0, head_room: 7.0, ..Default::default() };
        let out = compound_layout(&mut nodes, &mut edges, direction(Some(&g.dir)), &opt);
        Ok(Layout {
            width: out.width,
            height: out.height,
            nodes: nodes.iter().map(|c| [c.x, c.y, c.w, c.h]).collect(),
            edges: edges.iter().map(|e| e.route.chunks(3).map(|t| [t[0], t[1]]).collect()).collect(),
            routes: Some(edges.iter().map(|e| e.route.clone()).collect()),
        })
    });
}
