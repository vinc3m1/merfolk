// dugong (raw dagre pipeline, compound mode) runner. Usage: dugong <outdir> <reps> <input.json>...
// Conversion: groups become compound parents (no own size); an edge whose end is a group is
// redirected to that group's first leaf descendant, as Mermaid's dagre wrapper does.
use bakeoff::*;
use dugong::graphlib::{EdgeKey, Graph as G, GraphOptions};
use dugong::{layout, EdgeLabel, GraphLabel, NodeLabel, RankDir};

fn first_leaf(g: &Graph, kids: &[Vec<usize>], i: usize) -> Option<usize> {
    if !g.nodes[i].group {
        return Some(i);
    }
    kids[i].iter().find_map(|&k| first_leaf(g, kids, k))
}

fn main() {
    let args: Vec<String> = std::env::args().collect();
    run("dugong", &args[1], args[2].parse().unwrap(), &args[3..], |g| {
        let mut kids = vec![vec![]; g.nodes.len()];
        for (i, n) in g.nodes.iter().enumerate() {
            if n.parent >= 0 {
                kids[n.parent as usize].push(i);
            }
        }
        let mut dg: G<NodeLabel, EdgeLabel, GraphLabel> = G::new(GraphOptions { directed: true, multigraph: true, compound: true });
        let rankdir = match g.dir.as_str() {
            "BT" => RankDir::BT,
            "LR" => RankDir::LR,
            "RL" => RankDir::RL,
            _ => RankDir::TB,
        };
        dg.set_graph(GraphLabel { rankdir, nodesep: NODE_SEP, ranksep: RANK_SEP, edgesep: 20.0, ..Default::default() });
        for (i, n) in g.nodes.iter().enumerate() {
            let (w, h) = if n.group { (0.0, 0.0) } else { (n.w, n.h) };
            dg.set_node(format!("n{i}"), NodeLabel { width: w, height: h, ..Default::default() });
        }
        for (i, n) in g.nodes.iter().enumerate() {
            if n.parent >= 0 {
                dg.set_parent(format!("n{i}"), format!("n{}", n.parent));
            }
        }
        let mut keys = vec![];
        for (k, &(s, d)) in g.edges.iter().enumerate() {
            let (s2, d2) = (first_leaf(g, &kids, s).unwrap_or(s), first_leaf(g, &kids, d).unwrap_or(d));
            let name = format!("e{k}");
            dg.set_edge_named(format!("n{s2}"), format!("n{d2}"), Some(name.clone()), Some(EdgeLabel { minlen: 1, weight: 1.0, ..Default::default() }));
            keys.push(EdgeKey { v: format!("n{s2}"), w: format!("n{d2}"), name: Some(name) });
        }
        layout(&mut dg).map_err(|e| e.to_string())?;
        let gl = dg.graph().clone();
        let nodes = (0..g.nodes.len())
            .map(|i| {
                let l = dg.node(&format!("n{i}")).unwrap();
                [l.x.unwrap_or(f64::NAN), l.y.unwrap_or(f64::NAN), l.width, l.height]
            })
            .collect();
        let edges = keys
            .iter()
            .map(|k| dg.edge_by_key(k).map(|e| e.points.iter().map(|p| [p.x, p.y]).collect()).unwrap_or_default())
            .collect();
        Ok(Layout { width: gl.width, height: gl.height, nodes, edges, routes: None })
    });
}
