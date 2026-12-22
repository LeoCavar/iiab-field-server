/* global maplibregl, pmtiles */

/* --------------------------------------------------------------------------
 * Offline vector map viewer: MapLibre GL JS 5 (UMD) + PMTiles 4 (UMD), both
 * fully self-hosted. The style is generated from each archive's metadata so
 * Protomaps, OpenMapTiles and Shortbread archives all render sensibly.
 * ------------------------------------------------------------------------ */

const $ = (id) => document.getElementById(id);
const diag = (msg) => {
  const el = $("diag");
  if (el) el.textContent = msg;
};
const FONT = ["Noto Sans Regular"];
const BASE = new URL("./", document.baseURI).href;

const C = {
  bg: "#f3f1ec",
  land: "#f3f1ec",
  landuse: "#e9e4d8",
  park: "#dbe9d3",
  natural: "#dfe9d6",
  water: "#a8cbe4",
  waterline: "#8fb8d6",
  boundary: "#b9b0a6",
  building: "#e3dcd1",
  roadCasing: "#d7cfc4",
  road: "#ffffff",
  text: "#3a352f",
  halo: "#ffffff",
  poi: "#6b7f90"
};

const NAME = ["coalesce", ["get", "name:en"], ["get", "name"], ["get", "name:latin"]];

let map = null;
let currentFile = null;
let errorTimer = null;

if (typeof pmtiles === "undefined") {
  showError("PMTiles library failed to load. Reinstall the map assets.");
} else {
  const protocol = new pmtiles.Protocol();
  maplibregl.addProtocol("pmtiles", (params, abort) => protocol.tile(params, abort));
}

/* ---------------------------------- UI ---------------------------------- */

function showLoading(on) {
  $("loading").hidden = !on;
}

function showError(message) {
  const el = $("error");
  el.textContent = message;
  el.hidden = false;
  clearTimeout(errorTimer);
  errorTimer = setTimeout(() => { el.hidden = true; }, 9000);
}

function showEmpty(on) {
  $("empty").hidden = !on;
  if (on) $("map-select").hidden = true;
}

function fmtSize(bytes) {
  if (!bytes) return "";
  const mb = bytes / (1024 * 1024);
  if (mb >= 1024) return (mb / 1024).toFixed(1) + " GB";
  if (mb >= 10) return Math.round(mb) + " MB";
  return mb.toFixed(1) + " MB";
}

/* ------------------------------ style helpers --------------------------- */

function fill(id, source, layer, color, opacity) {
  const paint = { "fill-color": color };
  if (opacity != null) paint["fill-opacity"] = opacity;
  return { id, type: "fill", source, "source-layer": layer, paint };
}

function line(id, source, layer, color, width, dash, opacity) {
  const paint = { "line-color": color, "line-width": width };
  if (dash) paint["line-dasharray"] = dash;
  if (opacity != null) paint["line-opacity"] = opacity;
  return { id, type: "line", source, "source-layer": layer, paint };
}

function labels(id, source, layer, opts) {
  const o = opts || {};
  return {
    id,
    type: "symbol",
    source,
    "source-layer": layer,
    minzoom: o.minzoom || 0,
    layout: {
      "text-field": NAME,
      "text-font": FONT,
      "text-size": o.size || ["interpolate", ["linear"], ["zoom"], 2, 10, 6, 12, 10, 15, 14, 20],
      "text-anchor": "center",
      "text-max-width": 8,
      "text-padding": 4,
      "text-allow-overlap": false
    },
    paint: {
      "text-color": o.color || C.text,
      "text-halo-color": C.halo,
      "text-halo-width": o.halo || 1.3
    }
  };
}

function dots(id, source, layer) {
  return {
    id,
    type: "circle",
    source,
    "source-layer": layer,
    minzoom: 14,
    paint: {
      "circle-radius": ["interpolate", ["linear"], ["zoom"], 14, 2, 18, 5],
      "circle-color": C.poi,
      "circle-opacity": 0.85,
      "circle-stroke-color": "#ffffff",
      "circle-stroke-width": 0.6
    }
  };
}

function roadLayers(prefix, source, layer) {
  return [
    line(prefix + "-casing", source, layer, C.roadCasing,
      ["interpolate", ["linear"], ["zoom"], 6, 0.7, 12, 2.4, 16, 9]),
    line(prefix + "-fill", source, layer, C.road,
      ["interpolate", ["linear"], ["zoom"], 6, 0.35, 12, 1.5, 16, 6.5])
  ];
}

/* ----------------------------- style builders --------------------------- */

function protomapsLayers(has, source) {
  const L = [];
  if (has("earth")) L.push(fill("pm-earth", source, "earth", C.land));
  if (has("landuse")) L.push(fill("pm-landuse", source, "landuse", C.landuse, 0.85));
  if (has("natural")) L.push(fill("pm-natural", source, "natural", C.natural, 0.8));
  if (has("water")) L.push(fill("pm-water", source, "water", C.water));
  if (has("physical_line")) {
    L.push(line("pm-physical", source, "physical_line", C.waterline, 1));
  }
  if (has("boundaries")) {
    L.push(line("pm-boundary", source, "boundaries", C.boundary, 1, [3, 2], 0.55));
  }
  if (has("roads")) L.push.apply(L, roadLayers("pm-roads", source, "roads"));
  if (has("buildings")) {
    L.push(Object.assign(fill("pm-buildings", source, "buildings", C.building, 0.85), { minzoom: 13.5 }));
  }
  if (has("places")) L.push(labels("pm-places", source, "places"));
  if (has("pois")) L.push(dots("pm-pois", source, "pois"));
  return L;
}

function omtLayers(has, source) {
  const L = [];
  if (has("landcover")) L.push(fill("omt-landcover", source, "landcover", C.natural, 0.8));
  if (has("landuse")) L.push(fill("omt-landuse", source, "landuse", C.landuse, 0.8));
  if (has("park")) L.push(fill("omt-park", source, "park", C.park, 0.9));
  if (has("water")) L.push(fill("omt-water", source, "water", C.water));
  if (has("waterway")) {
    L.push(line("omt-waterway", source, "waterway", C.waterline,
      ["interpolate", ["linear"], ["zoom"], 8, 0.5, 16, 3]));
  }
  if (has("boundary")) {
    L.push(line("omt-boundary", source, "boundary", C.boundary, 1, [3, 2], 0.55));
  }
  if (has("transportation")) L.push.apply(L, roadLayers("omt-roads", source, "transportation"));
  if (has("building")) {
    L.push(Object.assign(fill("omt-buildings", source, "building", C.building, 0.85), { minzoom: 13.5 }));
  }
  if (has("place")) L.push(labels("omt-places", source, "place"));
  if (has("poi")) L.push(dots("omt-pois", source, "poi"));
  return L;
}

function shortbreadLayers(has, source) {
  const L = [];
  if (has("land")) L.push(fill("sb-land", source, "land", C.land));
  if (has("sites")) L.push(fill("sb-sites", source, "sites", C.landuse, 0.8));
  if (has("water_polygons")) L.push(fill("sb-water", source, "water_polygons", C.water));
  if (has("water_lines")) {
    L.push(line("sb-waterlines", source, "water_lines", C.waterline,
      ["interpolate", ["linear"], ["zoom"], 8, 0.5, 16, 3]));
  }
  if (has("boundary")) {
    L.push(line("sb-boundary", source, "boundary", C.boundary, 1, [3, 2], 0.55));
  }
  if (has("streets")) L.push.apply(L, roadLayers("sb-streets", source, "streets"));
  if (has("buildings")) {
    L.push(Object.assign(fill("sb-buildings", source, "buildings", C.building, 0.85), { minzoom: 13.5 }));
  }
  if (has("place_labels")) L.push(labels("sb-places", source, "place_labels"));
  if (has("street_labels")) {
    L.push(labels("sb-streetlabels", source, "street_labels", {
      minzoom: 14,
      size: ["interpolate", ["linear"], ["zoom"], 14, 11, 18, 14],
      color: "#5a544c",
      halo: 1
    }));
  }
  return L;
}

function genericLayers(ids, source) {
  const L = [];
  let i = 0;
  ids.forEach((id) => {
    if (id === "background") return;
    const safe = id.replace(/[^A-Za-z0-9_-]/g, "_") + "-" + (i++);
    L.push({
      id: "g-fill-" + safe, type: "fill", source, "source-layer": id,
      paint: { "fill-color": "#dbe4ec", "fill-opacity": 0.5 }
    });
    L.push({
      id: "g-line-" + safe, type: "line", source, "source-layer": id,
      paint: { "line-color": "#8fa6ba", "line-width": 1, "line-opacity": 0.75 }
    });
    L.push({
      id: "g-dot-" + safe, type: "circle", source, "source-layer": id,
      paint: { "circle-radius": 2, "circle-color": "#4a6b8a" }
    });
  });
  return L;
}

function vectorLayerIds(meta) {
  const ids = new Set();
  if (meta && Array.isArray(meta.vector_layers)) {
    meta.vector_layers.forEach((l) => { if (l && typeof l.id === "string") ids.add(l.id); });
  }
  if (ids.size === 0 && meta && meta.tilestats && Array.isArray(meta.tilestats.layers)) {
    meta.tilestats.layers.forEach((l) => { if (l && l.layer) ids.add(l.layer); });
  }
  return ids;
}

function buildStyle(meta, source) {
  const ids = vectorLayerIds(meta || {});
  const has = (n) => ids.has(n);
  let layers = [];

  if (has("earth") || has("roads") || has("places")) {
    layers = protomapsLayers(has, source);
  } else if (has("transportation") || has("water_name") || has("landcover")) {
    layers = omtLayers(has, source);
  } else if (has("streets") || has("water_polygons") || has("place_labels")) {
    layers = shortbreadLayers(has, source);
  }

  if (layers.length === 0) layers = genericLayers(ids, source);

  return {
    version: 8,
    glyphs: BASE + "glyphs/{fontstack}/{range}.pbf",
    sprite: BASE + "sprite",
    sources: {
      [source]: {
        type: "vector",
        url: "pmtiles://" + BASE + "data/" + encodeURIComponent(currentFile),
        attribution: (meta && meta.attribution) || ""
      },
      terrain: {
        type: "raster-dem",
        tiles: [BASE + "terrain/{z}/{x}/{y}.png"],
        tileSize: 256,
        encoding: "mapbox",
        maxzoom: 11,
        attribution: "Mapzen terrain tiles"
      }
    },
    layers: [
      { id: "bg", type: "background", paint: { "background-color": C.bg } },
      {
        id: "hillshade",
        type: "hillshade",
        source: "terrain",
        paint: {
          "hillshade-exaggeration": 0.55,
          "hillshade-shadow-color": "#708070",
          "hillshade-highlight-color": "#ffffff",
          "hillshade-accent-color": "#2f4a35"
        }
      }
    ].concat(layers)
  };
}

/* -------------------------------- map load ------------------------------- */

function fitToHeader(h) {
  const vals = [h.minLon, h.minLat, h.maxLon, h.maxLat];
  const valid = vals.every(Number.isFinite) && h.maxLon > h.minLon && h.maxLat > h.minLat;
  if (valid) {
    map.fitBounds([[h.minLon, h.minLat], [h.maxLon, h.maxLat]],
      { padding: 28, duration: 0, maxZoom: 14 });
  } else if (Number.isFinite(h.centerLon) && Number.isFinite(h.centerLat)) {
    map.jumpTo({
      center: [h.centerLon, h.centerLat],
      zoom: Number.isFinite(h.centerZoom) ? h.centerZoom : 2
    });
  }
}

async function loadMap(entry) {
  $("error").hidden = true;
  showLoading(true);
  showEmpty(false);
  diag("opening " + entry.file);

  if (map) { map.remove(); map = null; }
  currentFile = entry.file;

  let header = {};
  let meta = {};
  try {
    const archive = new pmtiles.PMTiles(BASE + "data/" + encodeURIComponent(entry.file));
    header = await archive.getHeader();
    meta = (await archive.getMetadata()) || {};
  } catch (err) {
    showLoading(false);
    diag("read failed: " + (err && err.message ? err.message : err));
    showError("Could not read " + entry.file + ": " + (err && err.message ? err.message : err));
    return;
  }
  diag("metadata layers: " + vectorLayerIds(meta).size);

  const title = meta.name || meta.title || entry.name || entry.file;
  const subtitle = meta.description || meta.attribution || fmtSize(entry.size) || "PMTiles archive";
  $("map-title").textContent = title;
  $("map-sub").textContent = subtitle;
  document.title = title + " · Offline Maps";

  const style = buildStyle(meta, "base");

  map = new maplibregl.Map({
    container: "map",
    style,
    center: [
      Number.isFinite(header.centerLon) ? header.centerLon : 0,
      Number.isFinite(header.centerLat) ? header.centerLat : 0
    ],
    zoom: Number.isFinite(header.centerZoom) ? Math.max(0, header.centerZoom - 1) : 1,
    maxZoom: 20,
    attributionControl: false,
    fadeDuration: 150
  });

  map.addControl(new maplibregl.NavigationControl({ visualizePitch: true }), "top-right");
  map.addControl(new maplibregl.ScaleControl({ maxWidth: 120, unit: "metric" }), "bottom-left");
  map.addControl(new maplibregl.AttributionControl({ compact: true }), "bottom-right");

  map.on("load", () => {
    showLoading(false);
    fitToHeader(header);
    if (vectorLayerIds(meta).size === 0) {
      showError("This archive does not publish layer metadata; showing a basic style.");
    }
  });

  map.on("error", (e) => {
    if (e && e.error) console.warn("map error:", e.error.message || e.error);
  });
}

/* --------------------------------- startup ------------------------------- */

async function fetchMaps() {
  diag("fetching maps.json…");
  try {
    const res = await fetch("maps.json?ts=" + Date.now(), { cache: "no-store" });
    diag("maps.json HTTP " + res.status);
    if (!res.ok) throw new Error("HTTP " + res.status);
    const data = await res.json();
    diag("maps.json: " + (Array.isArray(data) ? data.length + " archives" : "not an array"));
    return Array.isArray(data) ? data : [];
  } catch (err) {
    diag("fetch failed: " + err);
    return [];
  }
}

async function refreshList() {
  const maps = await fetchMaps();
  if (maps.length === 0) {
    if (map) { map.remove(); map = null; }
    showLoading(false);
    showEmpty(true);
    diag("index empty — copy .pmtiles into /sdcard/iiab-data/maps/");
    return false;
  }
  diag("index OK: " + maps.length + " archive(s)");

  showEmpty(false);
  const select = $("map-select");
  const previous = select.value || currentFile;

  select.innerHTML = "";
  maps.forEach((m) => {
    const opt = document.createElement("option");
    opt.value = m.file;
    opt.textContent = m.name || m.file;
    select.appendChild(opt);
  });
  select.hidden = maps.length < 2;

  const chosen = maps.find((m) => m.file === previous) || maps[0];
  select.value = chosen.file;
  select.onchange = () => {
    const entry = maps.find((m) => m.file === select.value);
    if (entry) loadMap(entry);
  };

  if (chosen.file !== currentFile || !map) await loadMap(chosen);
  return true;
}

refreshList();

/* When there are no maps, watch for newly copied archives. */
setInterval(() => {
  if (!map) refreshList();
}, 20000);
