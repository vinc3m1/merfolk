// The diagram families the oracle records, and Mermaid 12.2.0's diagram detection (detectType and its
// detectors, in Mermaid's order), for harvest.mjs. Each family has:
//
// - `diagramTypes`: the `diagramType` values mermaid.parse gives for it;
// - `project(db, diagramType)`: the full projection of Mermaid's database (every key, defaults too);
// - `compact(projection)`: the projection with default values left out, which `mermaid-db.json` holds;
// - `specs`: where its parser unit tests are, for harvest.mjs.
//
// The flowchart's projection is in oracle.mjs (it predates the families). See README.md for each shape.
import { unencodeEntities, projectFlowDb, compactFlowProjection, parserPackage } from './oracle.mjs';

const str = (v) => (v === undefined || v === null ? null : unencodeEntities(String(v)));
const strList = (v) => (Array.isArray(v) ? v.map((s) => unencodeEntities(String(s))) : []);
const bool = (v) => v === true;
const num = (v) => (typeof v === 'number' && Number.isFinite(v) ? v : null);
// A plain value as Mermaid holds it (JSON-safe): records, lists, strings, numbers, booleans.
const plain = (v) => {
  if (v === undefined || v === null) return null;
  if (typeof v === 'string') return unencodeEntities(v);
  if (typeof v === 'number') return Number.isFinite(v) ? v : String(v);
  if (typeof v === 'boolean') return v;
  if (Array.isArray(v)) return v.map(plain);
  if (v instanceof Map) return [...v.entries()].map(([k, x]) => ({ key: plain(k), value: plain(x) }));
  if (typeof v === 'object') {
    const out = {};
    for (const k of Object.keys(v)) out[k] = plain(v[k]);
    return out;
  }
  return String(v);
};
const common = (db) => ({
  accDescr: str(db.getAccDescription?.() || null),
  accTitle: str(db.getAccTitle?.() || null),
  title: str(db.getDiagramTitle?.() || null),
});
/** Names for Mermaid's numeric constants (LINETYPE, PLACEMENT, relationType, …), or the value itself. */
const nameOf = (table, value) => {
  for (const [k, v] of Object.entries(table ?? {})) if (v === value) return k;
  return value === undefined ? null : plain(value);
};

/**
 * The projection with default values left out: a key whose value is null, false, empty, 0 (for
 * [zeroKeys]) or an empty object is dropped, except [always] keys; at any depth, in lists too.
 */
function strip(value, always = [], zeroKeys = []) {
  if (Array.isArray(value)) return value.map((v) => strip(v, always, zeroKeys));
  if (!value || typeof value !== 'object') return value;
  const out = {};
  for (const [k, v] of Object.entries(value)) {
    const sv = strip(v, always, zeroKeys);
    const empty =
      sv === null ||
      sv === false ||
      (Array.isArray(sv) && sv.length === 0) ||
      (sv && typeof sv === 'object' && !Array.isArray(sv) && Object.keys(sv).length === 0) ||
      (sv === 0 && zeroKeys.includes(k));
    if (always.includes(k) || !empty) out[k] = sv;
  }
  return out;
}

// ---- Sequence ----

/**
 * SequenceDB: actors (participants and actors in declaration order, with their type, alias, links,
 * properties and box), boxes, and messages, which hold everything else in source order: messages
 * (by LINETYPE name: SOLID, DOTTED, SOLID_CROSS, SOLID_POINT, BIDIRECTIONAL_SOLID, …), notes (NOTE,
 * with PLACEMENT), blocks (LOOP_START, ALT_START, ALT_ELSE, PAR_START, PAR_AND, CRITICAL_OPTION,
 * BREAK_START, RECT_START and their ends), activations (ACTIVE_START, ACTIVE_END, and a message's
 * `activate`) and `autonumber` (AUTONUMBER, whose message is {start, step, visible}); and which
 * actors are created and destroyed, at which message.
 */
function projectSequence(db, diagramType) {
  const created = db.getCreatedActors?.() ?? new Map();
  const destroyed = db.getDestroyedActors?.() ?? new Map();
  const boxes = db.getBoxes();
  const actors = [];
  for (const [key, a] of db.getActors()) {
    actors.push({
      box: a.box ? boxes.indexOf(a.box) : null,
      created: num(created.get(key)),
      description: str(a.description),
      destroyed: num(destroyed.get(key)),
      id: unencodeEntities(key),
      links: plain(a.links) ?? {},
      name: str(a.name),
      properties: plain(a.properties) ?? {},
      type: str(a.type),
      wrap: bool(a.wrap),
    });
  }
  const messages = db.getMessages().map((m) => ({
    activate: bool(m.activate),
    centralConnection: num(m.centralConnection) ?? 0,
    from: str(m.from),
    id: str(m.id),
    message: typeof m.message === 'object' && m.message !== null ? plain(m.message) : str(m.message),
    placement: m.placement === undefined ? null : nameOf(db.PLACEMENT, m.placement),
    to: str(m.to),
    type: nameOf(db.LINETYPE, m.type),
    wrap: bool(m.wrap),
  }));
  return {
    ...common(db),
    actors,
    boxes: boxes.map((b) => ({ actorKeys: strList(b.actorKeys), fill: str(b.fill), name: str(b.name), wrap: bool(b.wrap) })),
    diagramType,
    messages,
    sequenceNumbersEnabled: bool(db.showSequenceNumbers?.()),
  };
}

// ---- State ----

/**
 * StateDB, as its getData() hands the states to the renderer: nodes (states, start and end states,
 * forks, joins, choices, composite states with their direction, concurrency dividers, notes and the
 * groups around them, each with its parent) and edges (transitions with labels, note links), plus
 * the classDefs, `click` links and the diagram's direction. Mermaid names a concurrency divider with
 * a random id (`id-<random>-<n>`); the projection numbers them `generated-1`, `generated-2`, … in node
 * order, everywhere they appear, so it is stable.
 */
function projectState(db, diagramType) {
  const data = db.getData();
  // Ids Mermaid makes up: `id-<random>-<n>` (generateId, for a concurrency region) and
  // `divider-id-<n>` (a counter its StateDB never resets), also inside derived ids such as
  // `id-…-2_start`. Each becomes `generated-<k>` or `divider-<k>`, numbered in order of first
  // appearance (nodes, then edges), wherever it appears.
  const renamed = new Map();
  const counts = { generated: 0, divider: 0 };
  const rename = (id) => {
    if (typeof id !== 'string') return str(id);
    return unencodeEntities(id).replace(/id-[0-9a-z]+-\d+|divider-id-\d+/g, (token) => {
      if (!renamed.has(token)) {
        const kind = token.startsWith('divider-id-') ? 'divider' : 'generated';
        counts[kind]++;
        renamed.set(token, `${kind}-${counts[kind]}`);
      }
      return renamed.get(token);
    });
  };
  const nodes = data.nodes.map((n) => ({
    cssClasses: str(n.cssClasses)?.trim().split(/\s+/).filter((c) => c.length > 0) ?? [],
    cssStyles: strList(n.cssStyles),
    description: (Array.isArray(n.description) ? strList(n.description) : n.description ? [str(n.description)] : []).map(rename),
    dir: str(n.dir),
    id: rename(n.id),
    isGroup: bool(n.isGroup),
    label: rename(n.label),
    parentId: n.parentId === undefined ? null : rename(n.parentId),
    position: str(n.position),
    shape: str(n.shape),
    type: str(n.type),
  }));
  const edges = data.edges.map((e) => ({
    arrowTypeEnd: str(e.arrowTypeEnd),
    classes: str(e.classes)?.trim().split(/\s+/).filter((c) => c.length > 0) ?? [],
    end: rename(e.end),
    id: rename(e.id),
    label: str(e.label),
    pattern: str(e.pattern),
    start: rename(e.start),
  }));
  const classDefs = [];
  for (const c of db.getClasses().values()) {
    classDefs.push({ id: unencodeEntities(c.id), styles: strList(c.styles), textStyles: strList(c.textStyles) });
  }
  const links = [];
  for (const [state, link] of db.getLinks?.() ?? new Map()) {
    links.push({ id: str(typeof state === 'object' ? state.id : state), tooltip: str(link.tooltip), url: str(link.url) });
  }
  return { ...common(db), classDefs, diagramType, direction: str(db.getDirection()), edges, links, nodes };
}

// ---- Class ----

/**
 * ClassDB: classes (id, generic type, label, members and methods with their visibility, classifier,
 * parameters and return type, annotations, styles, CSS classes, namespace, link, callback and
 * tooltip), relations (both ends' relation types and cardinalities by name: EXTENSION, COMPOSITION,
 * AGGREGATION, DEPENDENCY, LOLLIPOP; the line type LINE or DOTTED_LINE; the label), notes,
 * namespaces (their classes and nesting), lollipop interfaces, classDefs and the direction. The DOM
 * ids Mermaid gives classes count across parses, so they are left out.
 */
function projectClass(db, diagramType) {
  const member = (m) => ({
    classifier: str(m.classifier),
    id: str(m.id),
    memberType: str(m.memberType),
    parameters: str(m.parameters),
    returnType: str(m.returnType),
    text: str(m.text),
    visibility: str(m.visibility),
  });
  const classes = [];
  for (const c of db.getClasses().values()) {
    classes.push({
      annotations: strList(c.annotations),
      cssClasses: str(c.cssClasses)?.trim().split(/\s+/).filter((x) => x.length > 0) ?? [],
      haveCallback: bool(c.haveCallback),
      id: unencodeEntities(c.id),
      label: str(c.label),
      link: str(c.link),
      linkTarget: str(c.linkTarget),
      members: (c.members ?? []).map(member),
      methods: (c.methods ?? []).map(member),
      parent: str(c.parent),
      styles: strList(c.styles),
      text: str(c.text),
      tooltip: str(c.tooltip),
      type: str(c.type),
    });
  }
  const relationType = (t) => (t === 'none' ? 'none' : nameOf(db.relationType, t));
  const relations = db.getRelations().map((r) => ({
    id1: str(r.id1),
    id2: str(r.id2),
    lineType: nameOf(db.lineType, r.relation?.lineType),
    relationTitle1: str(r.relationTitle1),
    relationTitle2: str(r.relationTitle2),
    style: strList(r.style),
    title: str(r.title),
    type1: relationType(r.relation?.type1),
    type2: relationType(r.relation?.type2),
  }));
  const notes = [];
  for (const n of db.getNotes().values()) notes.push({ class: str(n.class), id: str(n.id), parent: str(n.parent), text: str(n.text) });
  const namespaces = [];
  for (const ns of db.getNamespaces().values()) {
    namespaces.push({
      children: [...(ns.children?.keys?.() ?? [])].map(str),
      classes: [...(ns.classes?.keys?.() ?? [])].map(str),
      explicit: bool(ns.explicit),
      id: str(ns.id),
      label: str(ns.label),
      notes: [...(ns.notes?.keys?.() ?? [])].map(str),
      parent: str(ns.parent),
    });
  }
  const classDefs = [];
  for (const c of (db.styleClasses ?? new Map()).values()) {
    classDefs.push({ id: unencodeEntities(c.id), styles: strList(c.styles), textStyles: strList(c.textStyles) });
  }
  const interfaces = (db.interfaces ?? []).map((i) => ({ classId: str(i.classId), id: str(i.id), label: str(i.label) }));
  return { ...common(db), classDefs, classes, diagramType, direction: str(db.getDirection()), interfaces, namespaces, notes, relations };
}

// ---- ER ----

/**
 * ErDB: entities (name, label, alias, attributes with type, name, keys and comment, CSS classes and
 * styles), relationships (both ends by entity name, the role, cardinalities ZERO_OR_ONE, ZERO_OR_MORE,
 * ONE_OR_MORE, ONLY_ONE, MD_PARENT, and IDENTIFYING or NON_IDENTIFYING), subgraphs, classDefs and the
 * direction. Entities' internal ids (`entity-NAME-n`) are written as their names.
 */
function projectEr(db, diagramType) {
  const names = new Map();
  const entities = [];
  for (const [name, e] of db.getEntities()) {
    names.set(e.id, name);
    entities.push({
      alias: str(e.alias),
      attributes: (e.attributes ?? []).map((a) => ({ comment: str(a.comment), keys: strList(a.keys), name: str(a.name), type: str(a.type) })),
      cssClasses: str(e.cssClasses)?.trim().split(/\s+/).filter((x) => x.length > 0) ?? [],
      cssStyles: strList(e.cssStyles),
      label: str(e.label),
      labelType: str(e.labelType),
      name: unencodeEntities(name),
    });
  }
  const entityName = (id) => str(names.get(id) ?? id);
  const relationships = db.getRelationships().map((r) => ({
    cardA: str(r.relSpec?.cardA),
    cardB: str(r.relSpec?.cardB),
    entityA: entityName(r.entityA),
    entityB: entityName(r.entityB),
    relType: str(r.relSpec?.relType),
    roleA: str(r.roleA),
  }));
  const classDefs = [];
  for (const c of db.getClasses().values()) {
    classDefs.push({ id: unencodeEntities(c.id), styles: strList(c.styles), textStyles: strList(c.textStyles) });
  }
  const subgraphs = (db.getSubGraphs?.() ?? []).map((s) => ({
    classes: strList(s.classes),
    cssStyles: strList(s.cssStyles),
    dir: str(s.dir),
    id: str(s.id),
    labelType: str(s.labelType),
    nodes: strList(s.nodes).map((n) => str(names.get(n) ?? n)),
    title: str(s.title),
  }));
  return { ...common(db), classDefs, diagramType, direction: str(db.getDirection()), entities, relationships, subgraphs };
}

// ---- Pie ----

/**
 * PieDB: the sections in insertion order (a label given twice keeps its first value, as addSection
 * does), each `label` and `value`, the value as JavaScript's String() writes it (what `showData`
 * prints: `-0` is `0`, a value past the largest double `Infinity`), and `showData`. The renderer's
 * settings (`pie:` config) are not in the database.
 */
function projectPie(db, diagramType) {
  const sections = [];
  for (const [label, value] of db.getSections()) sections.push({ label: unencodeEntities(String(label)), value: String(value) });
  return { ...common(db), diagramType, sections, showData: bool(db.getShowData()) };
}

// ---- Gantt ----

/**
 * The clock a gantt projection runs under: 2024-05-16T12:34:56.789 in UTC, a Thursday. Mermaid's gantt
 * code reads the current time (`new Date()`) for `after` and `until` ids it cannot find, for date
 * fields a `dateFormat` leaves out, and for its today line; record.mjs runs gantt sources in a child
 * process with `TZ=UTC` and `Date` fixed at this time (oracle.mjs, `isolated`). The conformance runners
 * pass merfolk the same time.
 */
export const GANTT_NOW = Date.UTC(2024, 4, 16, 12, 34, 56, 789);

/** A gantt time as the projection writes it: milliseconds since 1970 (UTC), `"Invalid Date"`, or null. */
const ganttTime = (v) => {
  if (v === undefined || v === null) return null;
  if (v instanceof Date || (typeof v === 'object' && typeof v.getTime === 'function')) {
    const t = v.getTime();
    return Number.isFinite(t) ? t : 'Invalid Date';
  }
  return plain(v);
};

/**
 * The gantt database: the settings (`dateFormat`, `axisFormat`, `tickInterval`, `todayMarker`,
 * `includes`, `excludes`, `inclusiveEndDates`, `weekday`), the sections, the links (`setLink`, after
 * Mermaid's `sanitizeUrl`), and the tasks as `getTasks()` schedules them for the renderer: `id`, `task`
 * (the label), `section`, `startTime`, `endTime`, `renderEndTime` (milliseconds), `manualEndTime`,
 * `processed`, the tags (`active`, `done`, `crit`, `milestone`, `vert`), `order` and `classes`. When
 * `getTasks()` throws (an invalid date, the first task with no start, excluded days without end), its
 * message is `tasksError` and there are no tasks.
 */
function projectGantt(db, diagramType) {
  let tasks = [];
  let tasksError = null;
  try {
    tasks = db.getTasks().map((t) => ({
      active: bool(t.active),
      classes: strList(t.classes),
      crit: bool(t.crit),
      done: bool(t.done),
      endTime: ganttTime(t.endTime),
      id: str(t.id),
      manualEndTime: bool(t.manualEndTime),
      milestone: bool(t.milestone),
      order: num(t.order),
      processed: bool(t.processed),
      renderEndTime: ganttTime(t.renderEndTime),
      section: str(t.section),
      startTime: ganttTime(t.startTime),
      task: str(t.task),
      vert: bool(t.vert),
    }));
  } catch (e) {
    tasksError = String(e?.message ?? e).split('\n')[0];
  }
  const links = [];
  for (const [id, url] of db.getLinks?.() ?? new Map()) links.push({ id: str(id), url: str(url) });
  return {
    ...common(db),
    axisFormat: str(db.getAxisFormat()),
    dateFormat: str(db.getDateFormat()),
    diagramType,
    excludes: strList(db.getExcludes()),
    inclusiveEndDates: bool(db.endDatesAreInclusive()),
    includes: strList(db.getIncludes()),
    links,
    sections: strList(db.getSections()),
    tasks,
    tasksError,
    tickInterval: str(db.getTickInterval() ?? null),
    todayMarker: str(db.getTodayMarker()),
    weekday: str(db.getWeekday()),
  };
}

// ---- Mindmap ----

/** MindmapDB's node types by name (its `nodeType` table has DEFAULT and NO_BORDER both 0). */
const MINDMAP_TYPES = ['DEFAULT', 'ROUNDED_RECT', 'RECT', 'CIRCLE', 'CLOUD', 'BANG', 'HEXAGON'];

/**
 * MindmapDB: the tree from getMindmap(), node by node in source order (which is the tree's preorder),
 * each with Mermaid's counter id, the id and description as written (after sanitizeText), the node
 * type by name, the level (indentation less the root's), its parent's id, the icon and class
 * decorations, and the colour section getData() assigns (the root's first-level branch, by index mod
 * 11, or the depth with `mindmap.colorBy: depth`).
 */
function projectMindmap(db, diagramType) {
  const root = db.getMindmap();
  // getData() assigns the sections, as the renderer has them (it reads `mindmap.colorBy`).
  if (root) db.getData();
  const nodes = [];
  const stack = root ? [[root, null]] : [];
  while (stack.length) {
    const [n, parent] = stack.pop();
    nodes.push({
      class: str(n.class),
      descr: str(n.descr),
      icon: str(n.icon),
      id: n.id,
      level: n.level,
      nodeId: str(n.nodeId),
      parent,
      section: num(n.section),
      type: MINDMAP_TYPES[n.type] ?? plain(n.type),
    });
    for (let i = n.children.length - 1; i >= 0; i--) stack.push([n.children[i], n.id]);
  }
  return { diagramType, nodes };
}

// ---- Timeline ----

/**
 * The timeline DB: the direction (`LR`, or `TD` from `timeline TD`), the sections in order, and the
 * tasks (time periods) from getTasks(), each with the section it was declared in (`""` before the
 * first), its text and its events, as written (Mermaid keeps the white space before a `:`). Task ids
 * are a counter Mermaid never resets, so they are left out. The title and accessibility fields are
 * the common DB's, which the timeline DB reaches through getCommonDb().
 */
function projectTimeline(db, diagramType) {
  const c = db.getCommonDb();
  const tasks = db.getTasks().map((t) => ({ events: strList(t.events), section: str(t.section), task: str(t.task) }));
  return {
    accDescr: str(c.getAccDescription() || null),
    accTitle: str(c.getAccTitle() || null),
    diagramType,
    direction: str(db.getDirection()),
    sections: strList(db.getSections()),
    tasks,
    title: str(c.getDiagramTitle() || null),
  };
}

// ---- Git graphs ----

/**
 * GitGraph's database (gitGraphAst.ts): the commits in `seq` order (id, message, type and the
 * `merge`'s own type by commitType name: NORMAL, REVERSE, HIGHLIGHT, MERGE, CHERRY_PICK; tags,
 * parents, branch, and a merge's `customId`), the branches in drawing order
 * (getBranchesAsObjArray) with each one's head, the current branch and head, the direction, and the
 * gitGraph settings the renderer reads (getConfig: mainBranchName, mainBranchOrder, showBranches,
 * showCommitLabel, rotateCommitLabel, parallelCommits). Mermaid names a commit without an id
 * `<seq>-<seven random hex digits>`; such an id (the pattern with the commit's own seq, on a commit
 * that is not a merge with a custom id) becomes `generated-<seq>`, wherever it appears (ids, parents,
 * heads, inside a cherry-pick's tags), so the file is stable and a deterministic id compares with it.
 */
function projectGit(db, diagramType) {
  const commitList = [...db.getCommits().values()].sort((a, b) => a.seq - b.seq);
  const renamed = new Map();
  for (const c of commitList) {
    const m = /^(\d+)-[0-9a-f]{7}$/.exec(String(c.id));
    if (m && Number(m[1]) === c.seq && !(c.type === db.commitType.MERGE && c.customId)) renamed.set(c.id, `generated-${c.seq}`);
  }
  const rename = (id) => {
    if (id === undefined || id === null) return null;
    const s = String(id);
    if (renamed.has(s)) return renamed.get(s);
    return unencodeEntities(s.replace(/\d+-[0-9a-f]{7}/g, (t) => renamed.get(t) ?? t));
  };
  const typeName = (t) => (t === undefined || t === null ? null : nameOf(db.commitType, t));
  const commits = commitList.map((c) => ({
    branch: str(c.branch),
    customId: bool(c.customId),
    customType: typeName(c.customType),
    id: rename(c.id),
    message: str(c.message),
    parents: (c.parents ?? []).map(rename),
    seq: num(c.seq),
    tags: (c.tags ?? []).map(rename),
    type: typeName(c.type),
  }));
  const heads = db.getBranches();
  const branches = db.getBranchesAsObjArray().map((b) => ({ head: rename(heads.get(b.name)), name: str(b.name) }));
  const cfg = db.getConfig?.() ?? {};
  const config = {
    mainBranchName: plain(cfg.mainBranchName),
    mainBranchOrder: plain(cfg.mainBranchOrder),
    parallelCommits: plain(cfg.parallelCommits),
    rotateCommitLabel: plain(cfg.rotateCommitLabel),
    showBranches: plain(cfg.showBranches),
    showCommitLabel: plain(cfg.showCommitLabel),
  };
  return {
    ...common(db),
    branches,
    commits,
    config,
    currentBranch: str(db.getCurrentBranch()),
    diagramType,
    direction: str(db.getDirection()),
    head: rename(db.getHead()?.id),
  };
}

// ---- User journey ----

/**
 * The journey DB: sections in order, tasks as getTasks() hands them to the renderer (each with its
 * section, name, score and people; the score is `Number()` of what was written, so it can be any
 * number, or NaN, recorded as the string "NaN"), and the actors (getActors(): everyone named on a
 * task, once each, sorted). getTasks() appends the tasks again on every call, so it is called once.
 */
function projectJourney(db, diagramType) {
  const tasks = db.getTasks().map((t) => ({
    people: strList(t.people),
    score: plain(t.score),
    section: str(t.section),
    task: str(t.task),
  }));
  return { ...common(db), actors: strList(db.getActors()), diagramType, sections: strList(db.getSections()), tasks };
}

// ---- Quadrant chart ----

/**
 * Records the quadrant DB's calls: its QuadrantBuilder keeps what was parsed where no getter reaches,
 * so `addPoint` and `addClass` are logged as the parser makes them (record() instruments the DB
 * once, before the parse it projects).
 */
function instrumentQuadrant(db) {
  const log = { points: [], classes: [] };
  db.merfolkLog = log;
  const clear = db.clear;
  db.clear = function (...a) {
    log.points.length = 0;
    log.classes.length = 0;
    return clear.apply(this, a);
  };
  const addPoint = db.addPoint;
  db.addPoint = function (textObj, className, x, y, styles) {
    const r = addPoint.call(this, textObj, className, x, y, styles);
    log.points.push({ className, x, y, styles: [...styles] });
    return r;
  };
  const addClass = db.addClass;
  db.addClass = function (name, styles) {
    const r = addClass.call(this, name, styles);
    log.classes.push({ name, styles: [...styles] });
    return r;
  };
}

/**
 * The quadrant DB: the title, the four quadrant labels, the axis labels (`xAxisLeft`, `xAxisRight`,
 * `yAxisBottom`, `yAxisTop`, "" for none; an arrow with nothing after it leaves ` ⟶ ` on the first),
 * the points in source order (Mermaid's builder holds them newest first): label, `:::` class, x and y
 * as `Number()` of the coordinate written (NaN as "NaN"), and their own styles (`radius`, `color`,
 * `strokeColor`, `strokeWidth`, as parseStyles reads them), and the classDefs (each name once, in
 * first-definition order, with the styles of its last definition). Labels are the built chart's,
 * after Mermaid's sanitizeText.
 */
function projectQuadrant(db, diagramType) {
  const log = db.merfolkLog ?? { points: [], classes: [] };
  const data = db.getQuadrantData();
  const axes = { xAxisLeft: '', xAxisRight: '', yAxisBottom: '', yAxisTop: '' };
  const xs = data.axisLabels.filter((l) => l.rotation === 0);
  const ys = data.axisLabels.filter((l) => l.rotation !== 0);
  if (xs.length === 2) [axes.xAxisLeft, axes.xAxisRight] = [xs[0].text, xs[1].text];
  else if (xs.length === 1) axes[xs[0].verticalPos === 'center' ? 'xAxisRight' : 'xAxisLeft'] = xs[0].text;
  if (ys.length === 2) [axes.yAxisBottom, axes.yAxisTop] = [ys[0].text, ys[1].text];
  else if (ys.length === 1) axes[ys[0].verticalPos === 'center' ? 'yAxisTop' : 'yAxisBottom'] = ys[0].text;
  const n = data.points.length;
  const style = (styles) => {
    const s = db.parseStyles(styles);
    return { color: str(s.color), radius: plain(s.radius), strokeColor: str(s.strokeColor), strokeWidth: str(s.strokeWidth) };
  };
  const points = log.points.map((p, i) => ({
    className: str(p.className),
    text: str(data.points[n - 1 - i]?.text?.text),
    x: plain(Number(p.x)),
    y: plain(Number(p.y)),
    ...style(p.styles),
  }));
  const classes = new Map();
  for (const c of log.classes) classes.set(c.name, c.styles);
  const classDefs = [...classes.entries()].map(([name, styles]) => ({ name: str(name), ...style(styles) }));
  for (const k of Object.keys(axes)) axes[k] = str(axes[k]);
  return {
    ...common(db),
    ...axes,
    classDefs,
    diagramType,
    points,
    quadrants: data.quadrants.map((q) => str(q.text.text)),
  };
}

// ---- XY chart and radar chart ----

/**
 * The XY chart DB (`getXYChartData()`): the x-axis (`band`: its categories; `linear`: min and max)
 * and the y-axis (min and max, Infinity and -Infinity before any data), each with its title; the
 * plots in source order: `type` (`bar`, `line`), `title`, `data` as the database's `[x, value]` pairs
 * (a value the series lacks is null), a line's `pointLabels`; and `orientation`, the chart config's
 * `chartOrientation` as the renderer reads it (`horizontal`, else `vertical`). Numbers that JSON cannot
 * hold are their String().
 */
function projectXyChart(db, diagramType) {
  const data = db.getXYChartData();
  const axis = (a) =>
    a.type === 'band'
      ? { categories: strList(a.categories), max: null, min: null, title: str(a.title), type: 'band' }
      : { categories: [], max: plain(a.max), min: plain(a.min), title: str(a.title), type: 'linear' };
  const plots = data.plots.map((p) => ({
    data: p.data.map(([x, v]) => [str(x), v === undefined ? null : plain(v)]),
    pointLabels: Array.isArray(p.pointLabels) ? strList(p.pointLabels) : null,
    title: str(p.title),
    type: p.type,
  }));
  const orientation = db.getChartConfig().chartOrientation === 'horizontal' ? 'horizontal' : 'vertical';
  return { ...common(db), diagramType, orientation, plots, xAxis: axis(data.xAxis), yAxis: axis(data.yAxis) };
}

/**
 * The radar DB: `axes` (`name`, `label`), `curves` (`name`, `label`, `entries`, in axis order for
 * entries written with axis names) and `options` (`showLegend`, `ticks` (at most 32), `max` (null
 * when unset), `min`, `graticule`).
 */
function projectRadar(db, diagramType) {
  const axes = db.getAxes().map((a) => ({ label: str(a.label), name: str(a.name) }));
  const curves = db.getCurves().map((c) => ({ entries: c.entries.map(plain), label: str(c.label), name: str(c.name) }));
  const o = db.getOptions();
  const options = { graticule: str(o.graticule), max: plain(o.max), min: plain(o.min), showLegend: o.showLegend === true, ticks: plain(o.ticks) };
  return { ...common(db), axes, curves, diagramType, options };
}
// ---- Sankey ----

/**
 * The sankey DB (sankeyDB.ts): `nodes` in first-mention order (each `id`, after Mermaid's
 * sanitizeText), `links` in source order (`source`, `target`, and `value`, JavaScript's `parseFloat` of
 * the third field as `String()` writes it: `NaN`, `Infinity`, `-0` is `0`), and `config`, the sankey
 * settings the renderer reads (`getConfig().sankey`, after the source's frontmatter and directives:
 * `width`, `height`, `linkColor`, `nodeAlignment`, `showValues`, `prefix`, `suffix`, `nodeWidth`,
 * `nodePadding`, `labelStyle`, `nodeColors`, `useMaxWidth`), each as Mermaid holds it.
 */
function projectSankey(db, diagramType) {
  const graph = db.getGraph();
  const cfg = db.getConfig?.() ?? {};
  const config = {};
  for (const k of SANKEY_SETTINGS) config[k] = cfg[k] === undefined ? null : plain(cfg[k]);
  return {
    ...common(db),
    config,
    diagramType,
    links: graph.links.map((l) => ({ source: str(l.source), target: str(l.target), value: String(l.value) })),
    nodes: graph.nodes.map((n) => ({ id: str(n.id) })),
  };
}

/**
 * What Mermaid's sankey renderer drew, read off its SVG (rendered under jsdom: d3-sankey's layout
 * needs no text measurement, so every number but the view box is Mermaid's own): `nodes` in the
 * database's order (`x`, `y` from the group's `translate`, `width`, `height`, `fill`), `links` in
 * order (`d`, `stroke` (a gradient as `gradient:<from>><to>` from its two stops), `strokeWidth`, and
 * the gradient's `x1` and `x2`), and `labels` (`x`, `y`, `dy`, `anchor`, `class`, `text`). Numbers are
 * as the attributes hold them: JavaScript's `String()` of the doubles.
 */
export function drawnSankey(svg) {
  const doc = new DOMParser().parseFromString(svg, 'image/svg+xml');
  const nodes = [...doc.querySelectorAll('g.nodes > g.node')].map((g) => {
    const m = /^translate\(([^,]*),([^)]*)\)$/.exec(g.getAttribute('transform') ?? '');
    const r = g.querySelector('rect');
    return { fill: r?.getAttribute('fill') ?? null, height: r?.getAttribute('height') ?? null, width: r?.getAttribute('width') ?? null, x: m ? m[1] : null, y: m ? m[2] : null };
  });
  const links = [...doc.querySelectorAll('g.links > g.link')].map((g) => {
    const p = g.querySelector('path');
    const grad = g.querySelector('linearGradient');
    let stroke = p?.getAttribute('stroke') ?? null;
    const out = { d: p?.getAttribute('d') ?? null, strokeWidth: p?.getAttribute('stroke-width') ?? null };
    if (grad) {
      const stops = [...grad.querySelectorAll('stop')].map((s) => s.getAttribute('stop-color'));
      stroke = `gradient:${stops[0]}>${stops[1]}`;
      out.x1 = grad.getAttribute('x1');
      out.x2 = grad.getAttribute('x2');
    }
    out.stroke = stroke;
    return out;
  });
  const labels = [...doc.querySelectorAll('g.node-labels > text')].map((t) => ({
    anchor: t.getAttribute('text-anchor'),
    class: t.getAttribute('class'),
    dy: t.getAttribute('dy'),
    text: unencodeEntities(t.textContent),
    x: t.getAttribute('x'),
    y: t.getAttribute('y'),
  }));
  return { labels, links, nodes };
}

const SANKEY_SETTINGS = ['width', 'height', 'linkColor', 'nodeAlignment', 'showValues', 'prefix', 'suffix', 'nodeWidth', 'nodePadding', 'labelStyle', 'nodeColors', 'useMaxWidth'];

// ---- Block diagram ----

/**
 * The block DB: every block in `getBlocksFlat()` order (the database's map, root first, a space block
 * and each of its copies `<id>-<k>`, blocks a `class` statement made), each with `id`, `type`, `label`,
 * `widthInColumns`, `columns`, `width` (a space's count), `directions` (a block arrow's, as lexed),
 * `classes`, `styles`, `colorIndex` (a composite's palette slot) and `children` (the ids of the blocks
 * the hierarchy holds under it, null for a block whose id is undefined); `edges` (`getEdges()`: `id`
 * (`<count>-<start>-<end>`), `start`, `end`, `label`, `arrowTypeStart`, `arrowTypeEnd`, `thickness`,
 * `pattern`, `directions`); `classDefs` (`getClasses()`: `id`, `styles`, `textStyles`). Mermaid's
 * made-up ids (`generateId`'s `id-<random>-<count>`, for space blocks and composites without an id)
 * become `generated-<k>` in the order their blocks appear, wherever they appear (labels too).
 */
function projectBlock(db, diagramType) {
  const flat = db.getBlocksFlat();
  const names = new Map();
  for (const b of flat) {
    const m = typeof b?.id === 'string' ? /^id-[0-9a-z]{1,12}-\d+/.exec(b.id) : null;
    if (m && !names.has(m[0])) names.set(m[0], 'generated-' + (names.size + 1));
  }
  const rename = (v) =>
    v === undefined || v === null ? null : unencodeEntities(String(v)).replace(/id-[0-9a-z]{1,12}-\d+/g, (g) => names.get(g) ?? g);
  const blocks = flat.map((b) => ({
    children: Array.isArray(b.children) ? b.children.map((c) => rename(c?.id)) : [],
    classes: strList(b.classes),
    colorIndex: plain(b.colorIndex),
    columns: plain(b.columns),
    directions: strList(b.directions),
    id: rename(b.id),
    label: rename(b.label),
    styles: strList(b.styles),
    type: str(b.type),
    width: plain(b.width),
    widthInColumns: plain(b.widthInColumns),
  }));
  const edges = db.getEdges().map((e) => ({
    arrowTypeEnd: str(e.arrowTypeEnd),
    arrowTypeStart: str(e.arrowTypeStart),
    directions: strList(e.directions),
    end: rename(e.end),
    id: rename(e.id),
    label: rename(e.label),
    pattern: str(e.pattern),
    start: rename(e.start),
    thickness: str(e.thickness),
  }));
  const classDefs = [...db.getClasses().values()].map((c) => ({ id: str(c.id), styles: strList(c.styles), textStyles: strList(c.textStyles) }));
  return { ...common(db), blocks, classDefs, diagramType, edges };
}

// ---- Architecture ----

/**
 * The architecture DB: `groups`, `nodes` (services, then junctions, as populateDb adds them: each
 * `id`, `type`, `icon`, `iconText`, `title`, `in`), `edges` (each end's id, side, arrow (`lhsInto`,
 * `rhsInto`) and `{group}` modifier, and the label `title`), the `align` hints (`layoutHints`), and
 * the settings the renderer reads (`config`: `padding`, `iconSize`, `fontSize`).
 */
function projectArchitecture(db, diagramType) {
  const groups = db.getGroups().map((g) => ({ icon: str(g.icon), id: str(g.id), in: str(g.in), title: str(g.title) }));
  const nodes = db.getNodes().map((n) => ({
    icon: str(n.icon),
    iconText: str(n.iconText),
    id: str(n.id),
    in: str(n.in),
    title: str(n.title),
    type: str(n.type),
  }));
  const edges = db.getEdges().map((e) => ({
    lhsDir: str(e.lhsDir),
    lhsGroup: bool(e.lhsGroup),
    lhsId: str(e.lhsId),
    lhsInto: bool(e.lhsInto),
    rhsDir: str(e.rhsDir),
    rhsGroup: bool(e.rhsGroup),
    rhsId: str(e.rhsId),
    rhsInto: bool(e.rhsInto),
    title: str(e.title),
  }));
  const layoutHints = db.getLayoutHints().map((h) => ({ direction: str(h.direction), members: strList(h.members) }));
  const config = db.getConfig();
  return {
    ...common(db),
    config: { fontSize: plain(config.fontSize), iconSize: plain(config.iconSize), padding: plain(config.padding) },
    diagramType,
    edges,
    groups,
    layoutHints,
    nodes,
  };
}

// ---- Packet ----

/**
 * The packet DB: its rows (`words`, as populate packs the blocks into rows of `bitsPerRow` bits, a
 * block across a row's end split, each piece `start`, `end`, `bits` (one less than its width for a
 * split piece, as Mermaid counts it) and `label`), and the settings the renderer reads (`config`, as
 * getConfig() gives it: `paddingY` already 10 more with `showBits`).
 */
function projectPacket(db, diagramType) {
  const words = db.getPacket().map((w) => w.map((b) => ({ bits: plain(b.bits), end: plain(b.end), label: str(b.label), start: plain(b.start) })));
  const c = db.getConfig();
  const config = {};
  for (const k of ['bitOrder', 'bitWidth', 'bitsPerRow', 'paddingX', 'paddingY', 'rowHeight', 'showBits']) config[k] = plain(c[k]);
  return { ...common(db), config, diagramType, words };
}

// ---- Kanban ----

/**
 * The kanban DB: what getData() hands the renderer, node by node: each column (`isGroup`) followed by
 * the cards whose `parentId` is its id (so a column id given twice lists the cards of both under each),
 * with `id`, `label` (after sanitizeText, twice), `level` (the indentation), `parentId`, and the card
 * metadata `ticket`, `priority` (as the YAML gave it: a number stays a number), `assigned` and `icon`.
 * `sections` are getSections(): the columns as the parser added them, with their own `icon` and
 * `cssClasses` (getData() leaves both out). `config` is the `kanban:` settings the renderer reads.
 */
function projectKanban(db, diagramType) {
  const data = db.getData();
  const nodes = data.nodes.map((n) => ({
    assigned: str(n.assigned),
    icon: str(n.icon),
    id: str(n.id),
    isGroup: bool(n.isGroup),
    label: str(n.label),
    level: num(n.level),
    parentId: str(n.parentId),
    priority: plain(n.priority),
    ticket: str(n.ticket),
  }));
  const sections = db.getSections().map((s) => ({
    cssClasses: str(s.cssClasses),
    icon: str(s.icon),
    id: str(s.id),
    label: str(s.label),
    level: num(s.level),
  }));
  const k = data.config?.kanban ?? {};
  const config = { sectionWidth: plain(k.sectionWidth), ticketBaseUrl: plain(k.ticketBaseUrl) };
  return { config, diagramType, nodes, sections };
}

// ---- Requirement diagram ----

/**
 * The requirement DB: requirements and elements in insertion order (a name given again keeps the
 * first), each with its fields as written (`requirementId`, `text`, `risk` and `verifyMethod` as the
 * DB's names, `Low`, `Test`, …; an element's `type` and `docRef`), `classes` (always starting with
 * `default`) and `cssStyles`; relationships (`type`, `src`, `dst`) in order; the classDefs (getClasses():
 * `id`, `styles`, `textStyles`); and the direction.
 */
function projectRequirement(db, diagramType) {
  const requirements = [...db.getRequirements().values()].map((r) => ({
    classes: strList(r.classes),
    cssStyles: strList(r.cssStyles),
    name: str(r.name),
    requirementId: str(r.requirementId),
    risk: str(r.risk),
    text: str(r.text),
    type: str(r.type),
    verifyMethod: str(r.verifyMethod),
  }));
  const elements = [...db.getElements().values()].map((e) => ({
    classes: strList(e.classes),
    cssStyles: strList(e.cssStyles),
    docRef: str(e.docRef),
    name: str(e.name),
    type: str(e.type),
  }));
  const relations = db.getRelationships().map((r) => ({ dst: str(r.dst), src: str(r.src), type: str(r.type) }));
  const classDefs = [...db.getClasses().values()].map((c) => ({ id: str(c.id), styles: strList(c.styles), textStyles: strList(c.textStyles) }));
  return { ...common(db), classDefs, diagramType, direction: str(db.getDirection()), elements, relations, requirements };
}

// ---- C4 ----

/**
 * The C4 DB as the renderer reads it: `shapes` (getC4ShapeArray(): every element, in the order its
 * alias first appeared), `boundaries` (getBoundaries(): the unnamed `global` one first, then each
 * boundary and deployment node in the order its alias first appeared), `rels` (getRels(), in the order
 * each from/to pair first appeared), each with every key the DB set on it, as it holds it: text fields
 * as `{text}`, a `$key="value"` argument where the DB stored it (under its own key, or as a whole
 * `{key: value}` object where a positional slot took it as is), `wrap` (undefined unless the root
 * `wrap` setting is on), offsets after parseInt (NaN as "NaN"). `c4Type` (the header keyword),
 * `title` (getTitle(): a `title` or `accTitle` statement, after sanitizeText), `accDescr`,
 * `c4ShapeInRow` and `c4BoundaryInRow` (after UpdateLayoutConfig).
 */
function projectC4(db, diagramType) {
  const element = (e) => {
    const out = {};
    for (const k of Object.keys(e)) out[k] = plain(e[k]);
    return out;
  };
  return {
    accDescr: str(db.getAccDescription?.() || null),
    boundaries: db.getBoundaries().map(element),
    c4BoundaryInRow: plain(db.getC4BoundaryInRow()),
    c4ShapeInRow: plain(db.getC4ShapeInRow()),
    c4Type: str(db.getC4Type()),
    diagramType,
    rels: db.getRels().map(element),
    shapes: db.getC4ShapeArray().map(element),
    title: str(db.getTitle() || null),
  };
}

// ---- Info ----

/**
 * The text Mermaid's info parser was last given (preprocessed as for every diagram, with the `\n`
 * fromText adds), kept by `instrumentInfo`: the info database drops what the grammar read, so the
 * projection parses that text again with Mermaid's own Langium parser package.
 */
let infoInput = null;

/** Wraps the info parser's `parse` (one object for every info diagram) so it keeps its input. */
function instrumentInfo(db, diagram) {
  const parser = diagram.parser;
  const parse = parser.parse;
  parser.parse = async (input) => {
    infoInput = input;
    return parse(input);
  };
}

/**
 * The info DB: `version` (getVersion(), what the renderer draws after a `v`), and `parsed`: the
 * `title`, `accTitle` and `accDescr` of the Langium tree for the text the parser was given (the last
 * of each, an empty one as none), which `infoParser.ts` reads and drops.
 */
async function projectInfo(db, diagramType) {
  const { parse } = await parserPackage();
  const ast = infoInput === null ? {} : await parse('info', infoInput);
  const parsed = { accDescr: str(ast.accDescr || null), accTitle: str(ast.accTitle || null), title: str(ast.title || null) };
  return { diagramType, parsed, version: str(db.getVersion()) };
}

/**
 * What the info renderer drew (the family's `drawn` hook): its one text's content, `x`, `y`,
 * `font-size`, `class` and `text-anchor`, and the SVG's `width` and `max-width` (it sets no height
 * and no view box).
 */
export function drawnInfo(svg) {
  const doc = new DOMParser().parseFromString(svg, 'image/svg+xml');
  const root = doc.documentElement;
  const t = doc.querySelector('text');
  const maxWidth = /max-width:\s*([^;]*);?/.exec(root.getAttribute('style') ?? '');
  const anchor = /text-anchor:\s*([^;]*);?/.exec(t?.getAttribute('style') ?? '');
  return {
    anchor: anchor ? anchor[1].trim() : null,
    class: t?.getAttribute('class') ?? null,
    fontSize: t?.getAttribute('font-size') ?? null,
    maxWidth: maxWidth ? maxWidth[1].trim() : null,
    text: t ? unencodeEntities(t.textContent) : null,
    width: root.getAttribute('width'),
    x: t?.getAttribute('x') ?? null,
    y: t?.getAttribute('y') ?? null,
  };
}

// ---- Ishikawa ----

/**
 * The Ishikawa DB (ishikawaDb.ts): the tree from getRoot(), node by node in preorder (which is source
 * order), each with its text (after sanitizeText) and its parent's place in that order (null for the
 * root, the effect). The DB keeps no levels, ids or settings. `title` is getDiagramTitle(): the DB sets
 * it to the root's text.
 */
function projectIshikawa(db, diagramType) {
  const nodes = [];
  const root = db.getRoot();
  const stack = root ? [[root, null]] : [];
  while (stack.length) {
    const [n, parent] = stack.pop();
    const index = nodes.length;
    nodes.push({ parent, text: str(n.text) });
    for (let i = n.children.length - 1; i >= 0; i--) stack.push([n.children[i], index]);
  }
  return { ...common(db), diagramType, nodes };
}

// ---- Event modeling ----

/**
 * The event modeling DB keeps the Langium tree it is given (`setAst`) where no getter reaches it, so
 * `record` wraps `setAst` once and keeps the last tree on the DB (`merfolkAst`). `clear()` empties it.
 */
function instrumentEventModeling(db) {
  const setAst = db.setAst;
  db.setAst = function (ast) {
    db.merfolkAst = null;
    const r = setAst.call(this, ast);
    db.merfolkAst = ast;
    return r;
  };
  const clear = db.clear;
  db.clear = function (...a) {
    db.merfolkAst = null;
    return clear.apply(this, a);
  };
}

/**
 * The event modeling DB: the tree's statements as Langium built them (each reference as its
 * `$refText`, every value as written: `entityIdentifier` is the qualified name's parts joined with
 * `.`, `dataInlineValue` and `dataBlockValue` the whole token, delimiters and all), then what
 * getState() lays out from them that no text measurement decides: the swimlanes (`index`, `label`)
 * in their drawing order, each frame's swimlane (`boxes`, in frame order) and the relations it draws
 * (`source` and `target` frame names, in order). `config` is the `eventmodeling:` padding the renderer
 * reads.
 */
function projectEventModeling(db, diagramType) {
  const ast = db.merfolkAst ?? {};
  const ref = (r) => (r ? str(r.$refText) : null);
  const frames = (ast.frames ?? []).map((f) => ({
    dataInlineValue: str(f.dataInlineValue),
    dataReference: ref(f.dataReference),
    dataType: str(f.dataType),
    entityIdentifier: str(f.entityIdentifier),
    modelEntityType: str(f.modelEntityType),
    name: str(f.name),
    reset: f.$type === 'EmResetFrame',
    sourceFrames: (f.sourceFrames ?? []).map(ref),
  }));
  const dataEntities = (ast.dataEntities ?? []).map((d) => ({ dataBlockValue: str(d.dataBlockValue), dataType: str(d.dataType), name: str(d.name) }));
  const noteEntities = (ast.noteEntities ?? []).map((n) => ({
    dataBlockValue: str(n.dataBlockValue),
    dataType: str(n.dataType),
    sourceFrame: ref(n.sourceFrame),
  }));
  const modelEntities = (ast.modelEntities ?? []).map((m) => ({ name: str(m.name) }));
  const statements = (list) => (list ?? []).map((s) => ref(s.entityIdentifier));
  const gwtEntities = (ast.gwtEntities ?? []).map((g) => ({
    given: statements(g.givenStatements),
    sourceFrame: ref(g.sourceFrame),
    then: statements(g.thenStatements),
    when: statements(g.whenStatements),
  }));
  const state = db.merfolkAst ? db.getState() : { boxes: [], relations: [], sortedSwimlanesArray: [] };
  const swimlanes = state.sortedSwimlanesArray.map((s) => ({ index: plain(s.index), label: str(s.label) }));
  const boxes = state.boxes.map((b) => ({ frame: str(b.frame.name), swimlane: plain(b.swimlane.index) }));
  const relations = state.relations.map((r) => ({ source: str(r.sourceBox.frame.name), target: str(r.targetBox.frame.name) }));
  return {
    ...common(db),
    boxes,
    config: { padding: plain(db.getConfig().padding) },
    dataEntities,
    diagramType,
    frames,
    gwtEntities,
    modelEntities,
    noteEntities,
    relations,
    swimlanes,
  };
}

// ---- Treemap ----

/**
 * The treemap DB: `nodes`, the tree under getRoot() (the outer nodes, each with its `children`), each
 * `kind` (`section` for a node buildHierarchy gives a children list, `leaf` for one it does not),
 * `name`, `value` (a leaf's, as JavaScript's `String()` writes the parsed number: `NaN` too),
 * `classSelector` and `cssCompiledStyles` (the styles of its class); `classDefs` (getClasses(): `id`,
 * `styles`, `textStyles`, in insertion order); `config`, the treemap settings the renderer reads
 * (getConfig(): `padding`, `diagramPadding`, `showValues`, `nodeWidth`, `nodeHeight`, `valueFormat`),
 * as Mermaid holds them.
 */
function projectTreemap(db, diagramType) {
  const node = (n) => ({
    children: Array.isArray(n.children) ? n.children.map(node) : null,
    classSelector: str(n.classSelector),
    cssCompiledStyles: strList(n.cssCompiledStyles),
    kind: Array.isArray(n.children) ? 'section' : 'leaf',
    name: str(n.name),
    value: n.value === undefined ? null : String(n.value),
  });
  const cfg = db.getConfig?.() ?? {};
  const config = {};
  for (const k of TREEMAP_SETTINGS) config[k] = cfg[k] === undefined ? null : plain(cfg[k]);
  return {
    ...common(db),
    classDefs: [...db.getClasses().values()].map((c) => ({ id: str(c.id), styles: strList(c.styles), textStyles: strList(c.textStyles) })),
    config,
    diagramType,
    nodes: (db.getRoot()?.children ?? []).map(node),
  };
}

const TREEMAP_SETTINGS = ['padding', 'diagramPadding', 'showValues', 'nodeWidth', 'nodeHeight', 'valueFormat'];

/**
 * What Mermaid's treemap renderer drew, read off its SVG (rendered under jsdom: d3's squarified layout
 * needs no text measurement, so the rectangles are Mermaid's own numbers): `sections` (the groups
 * with children, in d3's preorder, the root first and `hidden`) and `leaves` (in d3's leaf order), each
 * `x`, `y` (the group's `translate`, in the container below the title), `width`, `height`, `fill` (the
 * index of its fill colour among the distinct fills in drawing order: its colour slot, 0 for the
 * root's `transparent`), and `value` (the value text: the `valueFormat` output, `""` for none; absent
 * with `showValues: false`); `title` (its text) and `titleHeight` (the container's offset). Label texts
 * and font sizes depend on measured text, which jsdom fakes, and are not recorded.
 */
export function drawnTreemap(svg) {
  const doc = new DOMParser().parseFromString(svg, 'image/svg+xml');
  const fills = new Map();
  const slot = (f) => {
    if (!fills.has(f)) fills.set(f, fills.size);
    return fills.get(f);
  };
  const box = (g, rect) => {
    const m = /^translate\(([^,]*),([^)]*)\)$/.exec(g.getAttribute('transform') ?? '');
    return { height: rect?.getAttribute('height') ?? null, width: rect?.getAttribute('width') ?? null, x: m ? m[1] : null, y: m ? m[2] : null };
  };
  const sections = [...doc.querySelectorAll('g.treemapContainer > g.treemapSection')].map((g) => {
    const r = g.querySelector('rect.treemapSection');
    const out = { ...box(g, r), fill: slot(r?.getAttribute('fill') ?? ''), hidden: /display:\s*none/.test(r?.getAttribute('style') ?? '') };
    const v = g.querySelector('text.treemapSectionValue');
    if (v) out.value = unencodeEntities(v.textContent);
    return out;
  });
  const leaves = [...doc.querySelectorAll('g.treemapContainer > g.treemapLeafGroup')].map((g) => {
    const r = g.querySelector('rect.treemapLeaf');
    const out = { ...box(g, r), fill: slot(r?.getAttribute('fill') ?? '') };
    const v = g.querySelector('text.treemapValue');
    if (v) out.value = unencodeEntities(v.textContent);
    return out;
  });
  const container = doc.querySelector('g.treemapContainer');
  const offset = /^translate\(0, ([^)]*)\)$/.exec(container?.getAttribute('transform') ?? '');
  const title = doc.querySelector('text.treemapTitle');
  return { leaves, sections, title: title ? unencodeEntities(title.textContent) : null, titleHeight: offset ? offset[1] : null };
}

const keep = (extra) => ['diagramType', ...extra];

export const FAMILIES = {
  flowchart: {
    diagramTypes: ['flowchart', 'flowchart-v2', 'flowchart-elk'],
    detectorIds: ['flowchart-v2', 'flowchart-elk'],
    project: projectFlowDb,
    compact: compactFlowProjection,
    specs: ['packages/mermaid/src/diagrams/flowchart/parser'],
  },
  sequence: {
    diagramTypes: ['sequence'],
    detectorIds: ['sequence'],
    project: projectSequence,
    // Every message keeps its id and type; an actor its id, name, description and type.
    compact: (p) => strip(p, keep(['actors', 'boxes', 'messages', 'id', 'type', 'name', 'description', 'fill', 'actorKeys']), ['centralConnection']),
    specs: ['packages/mermaid/src/diagrams/sequence'],
  },
  state: {
    diagramTypes: ['stateDiagram'],
    detectorIds: ['stateDiagram'],
    project: projectState,
    compact: (p) => strip(p, keep(['nodes', 'edges', 'classDefs', 'direction', 'id', 'shape', 'label', 'start', 'end'])),
    specs: ['packages/mermaid/src/diagrams/state'],
  },
  class: {
    diagramTypes: ['classDiagram'],
    detectorIds: ['classDiagram'],
    project: projectClass,
    compact: (p) => strip(p, keep(['classes', 'relations', 'direction', 'id', 'label', 'id1', 'id2', 'type1', 'type2', 'lineType'])),
    specs: ['packages/mermaid/src/diagrams/class'],
  },
  er: {
    diagramTypes: ['er'],
    detectorIds: ['er'],
    project: projectEr,
    compact: (p) => strip(p, keep(['entities', 'relationships', 'direction', 'name', 'label', 'entityA', 'entityB', 'cardA', 'cardB', 'relType', 'roleA'])),
    specs: ['packages/mermaid/src/diagrams/er'],
  },
  pie: {
    diagramTypes: ['pie'],
    detectorIds: ['pie'],
    project: projectPie,
    compact: (p) => strip(p, keep(['sections', 'label', 'value'])),
    specs: ['packages/mermaid/src/diagrams/pie'],
    // The Langium grammar's own tests, which call the parser package's `pieParse` helper.
    tests: ['packages/parser/tests/pie.test.ts'],
    recordCalls: ['pieParse'],
  },
  gantt: {
    diagramTypes: ['gantt'],
    detectorIds: ['gantt'],
    project: projectGantt,
    // Every task keeps its id, label, section and times; the settings stay even when empty.
    compact: (p) =>
      strip(p, keep(['tasks', 'sections', 'dateFormat', 'axisFormat', 'todayMarker', 'weekday', 'id', 'task', 'section', 'startTime', 'endTime', 'order'])),
    specs: ['packages/mermaid/src/diagrams/gantt'],
    // Mermaid's ganttDb keeps its task index (`taskDb`) across diagrams and reads the clock, so each
    // source is recorded in a fresh process with TZ=UTC and the clock fixed at GANTT_NOW (oracle.mjs).
    isolated: true,
  },
  mindmap: {
    diagramTypes: ['mindmap'],
    detectorIds: ['mindmap'],
    project: projectMindmap,
    // Every node keeps its id, nodeId, descr, type, level and parent (null for the root).
    compact: (p) => strip(p, keep(['nodes', 'id', 'nodeId', 'descr', 'type', 'level', 'parent'])),
    specs: ['packages/mermaid/src/diagrams/mindmap'],
  },
  timeline: {
    diagramTypes: ['timeline'],
    detectorIds: ['timeline'],
    project: projectTimeline,
    // Every task keeps its section, text and events.
    compact: (p) => strip(p, keep(['direction', 'sections', 'tasks', 'section', 'task', 'events'])),
    specs: ['packages/mermaid/src/diagrams/timeline'],
  },
  gitgraph: {
    diagramTypes: ['gitGraph'],
    detectorIds: ['gitGraph'],
    project: projectGit,
    // Every commit keeps its id, type, parents and branch; a branch its name; the settings all of theirs.
    compact: (p) =>
      strip(p, keep(['commits', 'branches', 'config', 'direction', 'currentBranch', 'id', 'type', 'parents', 'branch', 'seq', 'name', 'mainBranchName', 'showBranches', 'showCommitLabel', 'rotateCommitLabel', 'parallelCommits', 'mainBranchOrder', 'message'])),
    specs: ['packages/mermaid/src/diagrams/git', 'packages/parser/tests/gitGraph.test.ts'],
  },
  journey: {
    diagramTypes: ['journey'],
    detectorIds: ['journey'],
    project: projectJourney,
    compact: (p) => strip(p, keep(['sections', 'tasks', 'actors', 'task', 'section', 'score', 'people'])),
    specs: ['packages/mermaid/src/diagrams/user-journey'],
  },
  quadrant: {
    diagramTypes: ['quadrantChart'],
    detectorIds: ['quadrantChart'],
    instrument: instrumentQuadrant,
    project: projectQuadrant,
    compact: (p) =>
      strip(p, keep(['points', 'quadrants', 'xAxisLeft', 'xAxisRight', 'yAxisBottom', 'yAxisTop', 'text', 'x', 'y', 'name'])),
    specs: ['packages/mermaid/src/diagrams/quadrant-chart'],
  },
  xychart: {
    diagramTypes: ['xychart'],
    detectorIds: ['xychart'],
    project: projectXyChart,
    // Every axis keeps its type, title and categories; every plot its type, title and data.
    compact: (p) => strip(p, keep(['orientation', 'plots', 'xAxis', 'yAxis', 'type', 'title', 'categories', 'data'])),
    specs: ['packages/mermaid/src/diagrams/xychart'],
  },
  radar: {
    diagramTypes: ['radar'],
    detectorIds: ['radar'],
    project: projectRadar,
    // Every axis and curve keeps its name and label, every curve its entries; the options all of theirs but an unset max.
    compact: (p) => strip(p, keep(['axes', 'curves', 'options', 'name', 'label', 'entries', 'graticule', 'min', 'showLegend', 'ticks']), ['min']),
    specs: ['packages/mermaid/src/diagrams/radar'],
    // The Langium grammar's own tests, which call the parser package's `radarParse` helper.
    tests: ['packages/parser/tests/radar.test.ts'],
    recordCalls: ['radarParse'],
  },
  sankey: {
    diagramTypes: ['sankey'],
    detectorIds: ['sankey'],
    project: projectSankey,
    // Every node keeps its id; every link its ends and value; the settings all of theirs but nodeColors.
    compact: (p) => strip(p, keep(['nodes', 'links', 'config', 'id', 'source', 'target', 'value', ...SANKEY_SETTINGS.filter((k) => k !== 'nodeColors')])),
    specs: ['packages/mermaid/src/diagrams/sankey'],
    // The spec prepares its texts with the diagram's own helper before it calls the grammar directly.
    passThrough: ['prepareTextForParsing'],
    // Its e2e fixtures set what they test (alignment, colours, widths) in the frontmatter's config.
    e2eConfig: true,
    // What the renderer drew is recorded too (`drawn`): the layout is d3-sankey's, without text.
    drawn: drawnSankey,
  },
  block: {
    diagramTypes: ['block'],
    detectorIds: ['block'],
    project: projectBlock,
    // Every block keeps its id, type, label and children; an edge its id, start, end and arrow types.
    compact: (p) =>
      strip(p, keep(['blocks', 'edges', 'classDefs', 'id', 'type', 'label', 'children', 'start', 'end', 'arrowTypeStart', 'arrowTypeEnd'])),
    specs: ['packages/mermaid/src/diagrams/block'],
  },
  architecture: {
    diagramTypes: ['architecture'],
    detectorIds: ['architecture'],
    project: projectArchitecture,
    compact: (p) => strip(p, keep(['groups', 'nodes', 'edges', 'id', 'type', 'lhsId', 'rhsId', 'lhsDir', 'rhsDir', 'direction', 'members'])),
    // The Langium grammar's own tests call the parser package's `architectureParse` helper.
    specs: ['packages/mermaid/src/diagrams/architecture', 'packages/parser/tests/architecture.test.ts'],
  },
  packet: {
    diagramTypes: ['packet'],
    detectorIds: ['packet'],
    project: projectPacket,
    compact: (p) => strip(p, keep(['words', 'start', 'end', 'bits', 'label', 'showBits'])),
    specs: ['packages/mermaid/src/diagrams/packet', 'packages/parser/tests/packet.test.ts'],
  },
  kanban: {
    diagramTypes: ['kanban'],
    detectorIds: ['kanban'],
    project: projectKanban,
    // Every node keeps its id, label, level and isGroup; the settings stay.
    compact: (p) => strip(p, keep(['nodes', 'sections', 'config', 'id', 'label', 'level', 'isGroup'])),
    specs: ['packages/mermaid/src/diagrams/kanban'],
  },
  requirement: {
    diagramTypes: ['requirement'],
    detectorIds: ['requirement'],
    project: projectRequirement,
    // Every requirement and element keeps all of its fields; a relationship its three.
    compact: (p) =>
      strip(p, keep(['requirements', 'elements', 'relations', 'classDefs', 'direction', 'name', 'type', 'requirementId', 'text', 'risk', 'verifyMethod', 'docRef', 'classes', 'src', 'dst', 'id', 'styles', 'textStyles'])),
    specs: ['packages/mermaid/src/diagrams/requirement'],
  },
  c4: {
    diagramTypes: ['c4'],
    detectorIds: ['c4'],
    project: projectC4,
    // Every element keeps its alias, label and kind; a relationship its ends, type and label; the
    // settings stay. `wrap: false` and empty texts are dropped as defaults.
    compact: (p) =>
      strip(p, keep(['shapes', 'boundaries', 'rels', 'c4Type', 'c4ShapeInRow', 'c4BoundaryInRow', 'alias', 'label', 'typeC4Shape', 'parentBoundary', 'from', 'to', 'type', 'text'])),
    specs: ['packages/mermaid/src/diagrams/c4'],
    // c4Db's clear() leaves commonDb's accDescription alone, so one diagram's `accDescr` would show in
    // every later one: each source is recorded in a fresh process.
    isolated: true,
  },
  info: {
    diagramTypes: ['info'],
    detectorIds: ['info'],
    // The parser's input is kept, to read the Langium tree the database drops (`parsed`).
    instrument: instrumentInfo,
    project: projectInfo,
    // The version and what was drawn always stay.
    compact: (p) => strip(p, keep(['version', 'drawn', 'text', 'x', 'y', 'fontSize', 'anchor', 'maxWidth'])),
    specs: ['packages/mermaid/src/diagrams/info'],
    // The Langium grammar's own tests, which call the parser package's `infoParse` helper.
    tests: ['packages/parser/tests/info.test.ts'],
    recordCalls: ['infoParse'],
    // What the renderer drew is recorded too (`drawn`): one text, at fixed coordinates.
    drawn: drawnInfo,
  },
  ishikawa: {
    diagramTypes: ['ishikawa'],
    detectorIds: ['ishikawa'],
    project: projectIshikawa,
    // Every node keeps its text and parent (null for the root).
    compact: (p) => strip(p, keep(['nodes', 'parent', 'text'])),
    specs: ['packages/mermaid/src/diagrams/ishikawa'],
  },
  eventmodeling: {
    diagramTypes: ['eventmodeling'],
    detectorIds: ['eventmodeling'],
    instrument: instrumentEventModeling,
    project: projectEventModeling,
    // Every frame keeps its name, type and identifier; every swimlane, box and relation all of theirs.
    compact: (p) =>
      strip(p, keep(['frames', 'swimlanes', 'boxes', 'relations', 'config', 'name', 'modelEntityType', 'entityIdentifier', 'index', 'label', 'frame', 'swimlane', 'source', 'target', 'padding'])),
    specs: ['packages/mermaid/src/diagrams/eventmodeling'],
    // The Langium grammar's own tests, which call the parser package's `eventModelingParse` helper.
    tests: ['packages/parser/tests/eventmodeling.test.ts'],
    // The database spec reads `SVGElement.prototype` as it loads: a bare class lets it load.
    domGlobals: ['SVGElement'],
  },
  treemap: {
    diagramTypes: ['treemap'],
    detectorIds: ['treemap'],
    project: projectTreemap,
    // Every node keeps its kind and name; a classDef its id and styles; the settings stay. A drawn
    // rectangle keeps its place, size and fill slot.
    compact: (p) =>
      strip(p, keep(['nodes', 'classDefs', 'config', 'kind', 'name', 'id', 'styles', 'textStyles', ...TREEMAP_SETTINGS, 'sections', 'leaves', 'x', 'y', 'width', 'height', 'fill'])),
    specs: ['packages/mermaid/src/diagrams/treemap'],
    // The Langium grammar's own tests, which parse with a local `parse` helper.
    tests: ['packages/parser/tests/treemap.test.ts'],
    // Its e2e fixtures set what they test (valueFormat) in the frontmatter's config.
    e2eConfig: true,
    // What the renderer drew is recorded too (`drawn`): the layout is d3's squarified treemap, without text.
    drawn: drawnTreemap,
  },
};

/** The family whose database `diagramType` is, or null. */
export function familyOfType(diagramType) {
  for (const [name, f] of Object.entries(FAMILIES)) if (f.diagramTypes.includes(diagramType)) return name;
  return null;
}

// ---- Mermaid's detectType, for harvesting ----

// Mermaid 12.2.0's frontmatter rule (diagram-api/regexes.ts) and directive rule.
const FRONTMATTER = /^-{3}\s*[\n\r](.*?)[\n\r]-{3}\s*[\n\r]+/s;
const DIRECTIVE = /%{2}{\s*(?:(\w+)\s*:|(\w+))\s*(?:(\w+)|((?:(?!}%{2}).|\r?\n)*))?\s*(?:}%{2})?/gi;

/** Mermaid's detectors in their order (diagram-orchestration.ts), as [id, test]. */
const DETECTORS = [
  ['error', (t) => t.toLowerCase().trim() === 'error'],
  ['---', (t) => t.toLowerCase().trimStart().startsWith('---')],
  ['flowchart-elk', (t) => /^\s*flowchart-elk/.test(t)],
  ['mindmap', (t) => /^\s*mindmap/.test(t)],
  ['architecture', (t) => /^\s*architecture/.test(t)],
  ['agentflow', (t) => /^\s*agentflow-beta\b/.test(t)],
  ['c4', (t) => /^\s*C4Context|C4Container|C4Component|C4Dynamic|C4Deployment/.test(t)],
  ['kanban', (t) => /^\s*kanban/.test(t)],
  ['classDiagram', (t) => /^\s*classDiagram/.test(t)],
  ['er', (t) => /^\s*erDiagram/.test(t)],
  ['gantt', (t) => /^\s*gantt/.test(t)],
  ['info', (t) => /^\s*info/.test(t)],
  ['pie', (t) => /^\s*pie/.test(t)],
  ['requirement', (t) => /^\s*requirement(Diagram)?/.test(t)],
  ['sequence', (t) => /^\s*sequenceDiagram/.test(t)],
  ['swimlane', (t) => /^\s*swimlane-beta\b/.test(t)],
  ['flowchart-v2', (t) => /^\s*(graph|flowchart)/.test(t)],
  ['timeline', (t) => /^\s*timeline/.test(t)],
  ['gitGraph', (t) => /^\s*gitGraph/.test(t)],
  ['stateDiagram', (t) => /^\s*stateDiagram/.test(t)],
  ['journey', (t) => /^\s*journey/.test(t)],
  ['quadrantChart', (t) => /^\s*quadrantChart/.test(t)],
  ['sankey', (t) => /^\s*sankey(-beta)?/.test(t)],
  ['packet', (t) => /^\s*packet(-beta)?/.test(t)],
  ['xychart', (t) => /^\s*xychart(-beta)?/.test(t)],
  ['block', (t) => /^\s*block(-beta)?/.test(t)],
  ['eventmodeling', (t) => /^\s*eventmodeling/.test(t)],
  ['treeView', (t) => /^\s*treeView-beta/.test(t)],
  ['radar', (t) => /^\s*radar-beta/.test(t)],
  ['ishikawa', (t) => /^\s*ishikawa(-beta)?\b/i.test(t)],
  ['treemap', (t) => /^\s*treemap/.test(t)],
  ['railroad', (t) => /^\s*railroad-beta/i.test(t)],
  ['railroadEbnf', (t) => /^\s*railroad-ebnf-beta/i.test(t)],
  ['railroadAbnf', (t) => /^\s*railroad-abnf-beta/i.test(t)],
  ['railroadPeg', (t) => /^\s*railroad-peg-beta/i.test(t)],
  ['venn', (t) => /^\s*venn-beta/.test(t)],
  ['wardley', (t) => /^\s*wardley-beta/i.test(t)],
  ['cynefin', (t) => /^\s*cynefin-beta(?:[\s:]|$)/.test(t)],
  ['usecase', (t) => /^\s*usecase-beta(?:\s|$)/.test(t)],
];

/**
 * Mermaid's detector id for `text` (what `mermaid.parse` would load), or null: as preprocessDiagram
 * and detectType do it, near enough for harvesting (frontmatter, directives and comment lines
 * removed, then each detector in order).
 */
export function detectorId(text) {
  let t = text.replace(/\r\n?/g, '\n').replace(FRONTMATTER, '');
  t = t.replace(DIRECTIVE, '');
  t = t.replace(/^\s*%%(?!{)[^\n]+\n?/gm, '').trimStart();
  t = t.replace(FRONTMATTER, '').replace(/\s*%%.*\n/gm, '\n');
  for (const [id, test] of DETECTORS) if (test(t)) return id;
  return null;
}

/** Whether `text` is a `family` diagram for harvesting. */
export function looksLike(text, family) {
  const id = detectorId(text);
  return id !== null && FAMILIES[family].detectorIds.includes(id);
}
