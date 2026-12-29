"use strict";

const screen = document.querySelector("#screen");
const nav = document.querySelector("#tabs");
const announcement = document.querySelector("#announcement");
const contactDialog = document.querySelector("#contact-dialog");
const tabs = { products: "Products", news: "News", saved: "Saved", company: "Company" };
const email = "info@reddotequipment.com";
const website = "https://www.reddotequipment.com";
const video = "https://www.youtube.com/watch?v=h5NnY9DURYc";
const states = new Map();
const productById = new Map();
const newsById = new Map();
const photoPositions = new Map();
let productOrigin = "products";
let newsOrigin = "news";
let category = "";
let query = "";
let groups = [];
let saved = new Map();
let imageRevision = 0;
const notificationItems = new Map();
const pair = ["", ""];
let compareFrom = "#products";
let library = [];
let libraryError = "";
let removing = "";
const pdfJobs = new Set();
const failedDownloads = new Set();

try {
  const records = JSON.parse(window.ReddotAndroid.saved());
  if (Array.isArray(records)) saved = new Map(records.filter(item => item && item.id && item.url)
    .map(item => [item.id, item]));
} catch {
  announcement.textContent = "Saved models could not be read.";
}
const shapes = {
  compare: '<path d="M3 4h7v16H3zM14 4h7v16h-7zM3 9h7m4 5h7"/>',
  download: '<path d="M12 3v12m-5-5 5 5 5-5M4 15v5h16v-5"/>',
  check: '<path d="M4 12l5 5L20 6"/>',
  products: '<rect x="3" y="3" width="7" height="7"/><rect x="14" y="3" width="7" height="7"/><rect x="3" y="14" width="7" height="7"/><rect x="14" y="14" width="7" height="7"/>',
  news: '<rect x="4" y="3" width="16" height="18"/><path d="M8 8h8m-8 4h8m-8 4h5"/>',
  saved: '<path d="M6 3h12v18l-6-4-6 4z"/>',
  company: '<path d="M3 21h18M6 21V5l10-2v18m4 0V10h-4M9 9h4m-4 4h4m-4 4h4"/>',
  search: '<circle cx="10.5" cy="10.5" r="5.5"/><path d="m15 15 5 5"/>',
  arrow: '<path d="M4 12h15m-6-6 6 6-6 6"/>',
  back: '<path d="M20 12H5m6 6-6-6 6-6"/>',
  pdf: '<path d="M13 3H4v18h16V10zm0 0v7h7M8 15h8m-8 3h5"/>',
  mail: '<rect x="3" y="5" width="18" height="14"/><path d="m4 7 8 6 8-6"/>',
  video: '<rect x="3" y="3" width="18" height="18"/><path d="m10 8 6 4-6 4z"/>'
};

function icon(name, size = 20) {
  return '<svg width="' + size + '" height="' + size + '" viewBox="0 0 24 24" aria-hidden="true" ' +
    'fill="none" stroke="currentColor" stroke-width="1.8">' +
    shapes[name] + "</svg>";
}

function text(value) {
  return String(value).replace(/[&<>"']/g, char =>
    ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[char]);
}


function route() {
  const [page, encoded = ""] = location.hash.substring(1).split("/");
  try {
    if (page === "product" || page === "news") return { page, id: decodeURIComponent(encoded) };
  } catch {
    return { page: "products", id: "" };
  }
  const known = ["updates", "compare", "downloads", "privacy", "support"].includes(page) ||
    Object.prototype.hasOwnProperty.call(tabs, page);
  return { page: known ? page : "products", id: "" };
}

function state(key) {
  return states.get(key) || {};
}

function getProduct(id) {
  return productById.get(id) || saved.get(id) || notified("product", id);
}

function getArticle(id) {
  return newsById.get(id) || notified("news", id);
}

function notified(page, id) {
  return notificationItems.get(page + ":" + id);
}

function takeNotification() {
  const pending = window.ReddotAndroid.takeNotification();
  if (!pending) return false;
  const target = JSON.parse(pending);
  const items = target.page === "updates" ? target.items : [target];
  notificationItems.clear();
  for (const item of items) notificationItems.set(item.page + ":" + item.id, item);
  if (target.page === "product") productOrigin = "products";
  if (target.page === "news") newsOrigin = "news";
  location.hash = target.page === "updates" ? "updates" : target.page + "/" + encodeURIComponent(target.id);
  return true;
}

function stateKey(path) {
  if (path.page === "products") return "catalog";
  if (path.page === "company") return "company";
  if (path.page === "product") {
    const product = getProduct(path.id);
    return product ? "product|" + product.url : "catalog";
  }
  if (path.page === "news") {
    const article = getArticle(path.id);
    return article ? "article|" + article.url : "news";
  }
  return "";
}

function request(key) {
  if (!key || state(key).loading) return;
  states.set(key, { ...state(key), loading: true, error: "" });
  window.ReddotAndroid.read(key);
}

function loadRoute(forceDetail = false) {
  if (route().page === "compare") {
    loadPair(forceDetail);
    return;
  }
  const key = stateKey(route());
  if (key && (!states.has(key) || (forceDetail && key.includes("|")))) request(key);
}

function saveLocally() {
  try {
    if (!window.ReddotAndroid.save(JSON.stringify([...saved.values()]))) {
      announcement.textContent = "Saved models could not be stored on this device.";
    }
  } catch {
    announcement.textContent = "Saved models could not be stored on this device.";
  }
}

function reindex(data) {
  groups = data.groups;
  productById.clear();
  for (const group of groups) {
    for (const item of group.items) {
      if (!productById.has(item.id)) productById.set(item.id, { ...item, category: group.title });
    }
  }
  if (!groups.some(group => group.id === category)) category = "";
  let changed = false;
  for (const [id, item] of saved) {
    const current = productById.get(id);
    if (!current || JSON.stringify(item) === JSON.stringify(current)) continue;
    saved.set(id, current);
    changed = true;
  }
  if (changed) saveLocally();
}

window.catalogUpdate = (key, data, loading, error) => {
  const previous = state(key);
  states.set(key, { data: data || previous.data, loading, error });
  if (data && key === "catalog") reindex(data);
  if (data && key === "news") {
    newsById.clear();
    for (const item of data.items) newsById.set(item.id, item);
  }
  loadRoute();
  const path = route();
  if (path.page === "products" && key === "catalog" && screen.querySelector("#search")) updateCatalog();
  else if ((path.page === "compare" && (key === "catalog" || pairKeys().includes(key))) ||
      (path.page === "saved" && key === "catalog") || stateKey(path) === key ||
      (key === "catalog" && path.page === "product") || (key === "news" && path.page === "news")) render(false);
};

function modelText(model) {
  return text(model).replace(/\//g, "/<wbr>");
}

function heading(title, caption = "") {
  return '<h1 class="page-title">' + text(title) + "</h1>" +
    (caption ? '<p class="intro">' + text(caption) + "</p>" : "");
}

function requestStatus(key) {
  const { data, loading, error } = state(key);
  if (!error) {
    return loading && !data ? '<p class="request-status" role="status">Loading from REDDOT…</p>' : "";
  }
  const message = data ? "Refresh incomplete. Showing available cached content." :
    "Could not load from REDDOT. Check your connection or try again later.";
  return '<div class="request-status request-error"><div><span role="status">' + text(message) + '</span>' +
    '<details><summary>Connection details</summary>' + text(error) + '</details></div>' +
    '<button type="button" class="button" data-retry="' + text(key) + '">Retry</button></div>';
}

function image(url, className, alt, lazy = true) {
  if (!url) return '<span class="' + className + ' image-empty"></span>';
  return '<img class="' + className + '" src="/media?source=' + encodeURIComponent(url) + '&amp;revision=' + imageRevision +
    '" alt="' + text(alt) + '" decoding="async" draggable="false"' + (lazy ? ' loading="lazy"' : "") + '>';
}

function saveButton(product) {
  const active = saved.has(product.id);
  const label = (active ? "Remove from saved: " : "Save ") + product.model;
  return '<button type="button" class="save" data-save="' + text(product.id) +
    '" aria-label="' + text(label) + '" aria-pressed="' + active + '">' + icon("saved", 18) + "</button>";
}

function productLink(product) {
  return '#product/' + encodeURIComponent(product.id);
}

function productCard(product) {
  return '<article class="product-card"><a class="product-link" data-product href="' + productLink(product) + '">' +
    '<div class="product-thumb">' + image(product.image, "product-photo", "") + '</div>' +
    '<div class="card-copy"><h3>' + modelText(product.model) + "</h3>" +
    (product.capacity ? '<span class="capacity">' + text(product.capacity) + '</span>' : "") + '</div></a>' +
    saveButton(product) + "</article>";
}

function productGrid(products) {
  return '<div class="grid">' + products.map(productCard).join("") + "</div>";
}

function filters() {
  const choices = [{ id: "", title: "All" }, ...groups];
  return groups.length ? choices.map(group => '<button class="chip" type="button" data-category="' + text(group.id) +
    '" aria-pressed="' + (group.id === category) + '">' + text(group.title) + "</button>").join("") : "";
}

function selectedGroups() {
  return category ? groups.filter(group => group.id === category) : groups;
}

function filteredList() {
  const catalog = state("catalog");
  if (!catalog.data) return catalog.error ?
    '<div class="empty">Your saved models and offline brochures are still on this device.<br>' +
    '<a class="button" href="#saved">Open Saved</a></div>' : "";
  const term = query.trim().toLowerCase();
  const ids = new Set();
  const urls = new Set();
  const sections = selectedGroups().map(group => {
    const products = group.items.filter(item => {
      if (!item.model.toLowerCase().includes(term) || ids.has(item.id) || urls.has(item.url)) return false;
      ids.add(item.id);
      urls.add(item.url);
      return true;
    });
    if (group.unavailable) return '<section class="product-group"><div class="section-header"><h2>' + text(group.title) +
      '</h2></div><div class="empty">This category is unavailable. Use Retry to load it.</div></section>';
    if (!products.length) return "";
    return '<section class="product-group"><div class="section-header"><h2>' + text(group.title) +
      '</h2><span class="count">' + products.length + (products.length === 1 ? " product" : " products") +
      "</span></div>" + productGrid(products) + "</section>";
  }).join("");
  return sections || '<div class="empty">No models match your search in this catalog view.</div>';
}

function featuredCard() {
  const group = selectedGroups().find(entry => entry.items.length);
  if (!group) return "";
  const product = group.items[0];
  const modelClass = product.model.length > 16 ? ' class="long-model"' : '';
  return '<section class="hero"><div class="hero-content"><p class="eyebrow">' + text(group.title) +
    '</p><h2' + modelClass + '>' + modelText(product.model) + '</h2><a href="' + productLink(product) +
    '" data-product class="button primary">View model ' + icon("arrow", 15) + "</a></div>" +
    image(product.image, "hero-machine", "", false) + "</section>";
}

function catalogPage() {
  return '<div class="equipment-head">' + heading("Equipment") + '<div id="compare-start">' + compareButton() +
    '</div></div><div id="catalog-status">' + requestStatus("catalog") +
    '</div><div id="catalog-feature">' + featuredCard() + '</div><label class="search">' + icon("search", 19) +
    '<input id="search" type="search" aria-label="Search models" aria-describedby="search-scope" placeholder="Search models" value="' +
    text(query) + '" autocomplete="off" spellcheck="false"></label>' +
    '<p id="search-scope" class="search-scope">Search covers loaded models in the selected category.</p>' +
    '<div id="filters" class="filters" aria-label="Product categories">' + filters() +
    '</div><section id="product-list">' + filteredList() + "</section>";
}

function updateCatalog() {
  screen.querySelector("#compare-start").innerHTML = compareButton();
  screen.querySelector("#catalog-status").innerHTML = requestStatus("catalog");
  screen.querySelector("#catalog-feature").innerHTML = featuredCard();
  screen.querySelector("#filters").innerHTML = filters();
  screen.querySelector("#product-list").innerHTML = filteredList();
}

function productGallery(product, photos) {
  if (photos.length <= 1) {
    return photos.length ? '<div class="detail-media">' + image(photos[0], "detail-photo", product.model, false) + '</div>' : "";
  }
  const slides = photos.map((url, i) =>
    image(url, "gallery-slide", product.model + " photo " + (i + 1) + " of " + photos.length, i > 0)).join("");
  const thumbnails = photos.map((url, i) =>
    '<button class="gallery-thumb" type="button" data-photo-index="' + i + '" aria-label="View photo ' +
    (i + 1) + '" aria-pressed="false">' + image(url, "thumb-photo", "") + '</button>').join("");
  return '<section class="detail-media" data-gallery="' + text(product.id) + '" aria-label="' +
    text(product.model) + ' photos"><div class="gallery-stage">' +
    '<div class="gallery-track" data-gallery-track>' + slides + '</div>' +
    '<span class="gallery-count" data-gallery-count role="status">1 / ' + photos.length + '</span>' +
    '<button class="gallery-arrow previous" type="button" data-photo-step="-1" aria-label="Previous photo" disabled>' +
    icon("back", 16) + '</button><button class="gallery-arrow next" type="button" data-photo-step="1" aria-label="Next photo">' +
    icon("arrow", 16) + '</button></div><div class="gallery-thumbnails" aria-label="Choose a photo">' +
    thumbnails + '</div></section>';
}

function blocks(content, showImages = true) {
  return content.map(([kind, value, alt]) => kind === "text" ?
    '<p class="body-text">' + text(value) + '</p>' :
    (showImages ? image(value, "article-photo", alt || "") : "")).join("");
}

function productPage(id) {
  const product = getProduct(id);
  const back = '<div class="detail-top"><a class="back" href="#' + productOrigin + '">' + icon("back", 17) +
    ' Back</a>' + (product ? saveButton(product) : "") + '</div>';
  if (!product) return back + requestStatus("catalog") +
    (state("catalog").loading ? "" : '<div class="empty">This model is unavailable in the loaded catalog.</div>');
  const key = "product|" + product.url;
  const details = state(key).data;
  const photos = details?.photos.length ? details.photos : [product.image].filter(Boolean);
  const pdfs = (details?.pdfs || []).map((url, i, list) =>
    pdfActions(url, product.model, i, list.length)).join("");
  const sections = details ?
    (details.specs.length ? '<div class="section-header"><h2>Specifications</h2></div><dl class="specs">' +
      details.specs.map(([name, value]) => '<div>' + (name ? '<dt>' + text(name) + '</dt>' : "") +
        '<dd>' + text(value) + '</dd></div>').join("") + '</dl>' : "") +
    (details.description.length ? '<details class="description"><summary>Product description</summary>' +
      blocks(details.description, false) + '</details>' : "") : "";
  return back + productGallery(product, photos) + '<p class="eyebrow">' + text(product.category || "") + "</p>" +
    heading(details?.model || product.model, details?.title || "") + requestStatus(key) +
    '<div class="actions">' + pdfs + compareButton(id) + '<a class="button" href="mailto:' + email + '">' +
    icon("mail", 17) + ' Email REDDOT</a></div>' + sections +
    '<a class="text-link" href="' + text(product.url) + '">View on REDDOT website ' + icon("arrow", 16) + "</a>";
}

function savedPage() {
  const products = [...saved.values()];
  const body = products.length ? productGrid(products) :
    '<div class="empty">Tap the bookmark on a model to save it here.<br>' +
    '<a class="button" href="#products">Browse equipment ' + icon("arrow", 15) + "</a></div>";
  const shelf = '<a class="shelf" href="#downloads">' + icon("download", 21) +
    '<strong>Offline brochures</strong><span>' + library.length + '</span>' + icon("arrow", 16) + '</a>';
  return heading("Saved models", products.length ? products.length +
    (products.length === 1 ? " saved model" : " saved models") : "") + shelf + body;
}

function newsPage(id) {
  if (id) {
    const back = '<div class="detail-top"><a class="back" href="#' + newsOrigin + '">' + icon("back", 17) + " Back</a></div>";
    const item = getArticle(id);
    if (!item) return back + requestStatus("news") +
      (state("news").loading ? "" : '<div class="empty">This article is unavailable in the loaded news list.</div>');
    const key = "article|" + item.url;
    const article = state(key).data;
    // v0.4.0 stored images alongside the article text.
    const cover = article?.cover || article?.body.find(([kind]) => kind === "image");
    return back + heading(article?.title || item.title) + '<p class="date">' + text(article?.date || item.date) + '</p>' +
      requestStatus(key) + (cover ? image(cover[1], "article-photo article-cover", cover[2] || item.title, false) : "") +
      (article ? blocks(article.body, false) : "") + '<a class="text-link" href="' +
      text(item.url) + '">Read on REDDOT website ' + icon("arrow", 15) + "</a>";
  }
  const list = state("news").data;
  const articles = (list?.items || []).map(item =>
    '<a class="news-entry' + (item.image ? " has-photo" : "") + '" data-news href="#news/' + encodeURIComponent(item.id) + '">' +
    (item.image ? image(item.image, "news-thumb", "") : "") + '<div><h2>' +
    text(item.title) + '</h2><p>' + text(item.date) + '</p></div>' + icon("arrow", 18) + "</a>").join("");
  return heading("News", list ? list.items.length + " articles" : "") + requestStatus("news") +
    '<div class="news-list">' + articles + "</div>";
}

function updatesPage() {
  const items = [...notificationItems.values()].map(item => {
    const product = item.page === "product";
    const title = product ? item.model : item.title;
    return '<a class="news-entry" ' + (product ? "data-product" : "data-news") +
      ' href="#' + item.page + '/' + encodeURIComponent(item.id) + '"><div><p class="eyebrow">' +
      (product ? "Product" : "News") + '</p><h2>' + text(title) + '</h2></div>' + icon("arrow", 18) + '</a>';
  }).join("");
  const back = '<div class="detail-top"><a class="back" href="#products">' + icon("back", 17) + " Back</a></div>";
  return back + heading("Website updates") +
    (items ? '<div class="news-list">' + items + '</div>' : '<div class="empty">No updates to show.</div>');
}

function companyPage() {
  const company = state("company").data;
  return heading("Company") + '<div class="help-links"><a href="#privacy">Privacy policy ' + icon("arrow", 15) +
    '</a><a href="#support">App support ' + icon("arrow", 15) + '</a></div>' +
    '<section class="company-card"><h2>REDDOT Equipment</h2><p>REDDOT supplies forklifts, pallet trucks, stackers ' +
    'and other material handling equipment to customers around the world.</p></section>' +
    '<a class="video-card" href="' + video + '"><span class="video-cover" aria-hidden="true">' +
    icon("video", 52) + '</span><span class="video-caption">Watch the REDDOT factory video ' +
    icon("arrow", 19) + '</span></a><a class="button mail-contact" href="mailto:' + email + '">' +
    icon("mail", 18) + " " + email + '</a><br><a class="text-link" href="' + website +
    '/company-profile">Company profile ' + icon("arrow", 16) + "</a>" + requestStatus("company") +
    (company ? '<section aria-label="Company profile">' + blocks(company.body) + '</section>' : "");
}

function backLink(target) {
  return '<div class="detail-top"><a class="back" href="' + text(target) + '">' + icon("back", 17) + ' Back</a></div>';
}

function infoPage(page) {
  const policy = page === "privacy";
  const info = window.reddotInfo[page];
  return backLink("#company") + heading(info.title, info.intro) + '<article class="reading">' +
    info.blocks.map(([title, copy]) => '<h2>' + text(title) + '</h2><p>' + text(copy) + '</p>').join("") +
    '<a class="text-link" href="mailto:' + email + '">' + icon("mail", 17) + email + '</a><br>' +
    '<a class="text-link" href="' + website + (policy ? "/privacy-policy" : "/contact-us") + '">' +
    (policy ? "Website privacy policy" : "Contact REDDOT online") + icon("arrow", 16) + '</a></article>';
}

function choices() {
  // Saved and notified models can still be opened when the catalog isn't available.
  const options = new Map([...saved, ...productById]);
  for (const item of notificationItems.values()) {
    if (item.page === "product" && !options.has(item.id)) options.set(item.id, item);
  }
  return [...options.values()];
}

function compareButton(id = "") {
  if (choices().length < 2) return "";
  return '<button class="button compare" type="button" data-compare="' + text(id) + '">' +
    icon("compare", 17) + ' Compare</button>';
}

function startCompare(first) {
  compareFrom = first && productOrigin !== "compare" ? location.hash : "#products";
  if (first) pair[0] = first;
  location.hash = "compare";
}

const compareKey = product => "product|" + product.url;
const pairKeys = () => pair.map(getProduct).filter(Boolean).map(compareKey);

// WebView restores its URL on rotation, but loses in-memory dropdown selections.
function restorePair() {
  const parts = location.hash.split("/");
  if (parts[0] !== "#compare" || parts.length !== 3) return;
  try {
    const ids = parts.slice(1).map(decodeURIComponent);
    if (ids[0] && ids[1] && ids[0] !== ids[1]) [pair[0], pair[1]] = ids;
  } catch {
    // A malformed fragment falls back to the available models.
  }
}

function loadPair(retryFailed = false) {
  if (state("catalog").loading && !state("catalog").data &&
      pair.some(id => id && !getProduct(id))) return;
  const options = choices();
  if (!getProduct(pair[0])) pair[0] = options[0]?.id || "";
  if (!getProduct(pair[1]) || pair[1] === pair[0]) {
    pair[1] = options.find(p => p.id !== pair[0])?.id || "";
  }
  if (pair.every(Boolean)) {
    const hash = "#compare/" + pair.map(encodeURIComponent).join("/");
    if (hash !== location.hash) history.replaceState(null, "", hash);
  }
  for (const key of pairKeys()) {
    if (!states.has(key) || (retryFailed && state(key).error)) request(key);
  }
}

function specsFor(product) {
  const values = new Map();
  if (!product) return values;
  const add = (name, value) => {
    const label = (name || "").trim().replace(/[:：]$/, "").trim().replace(/\s+/g, " ") || "Other features";
    const key = label.toLowerCase()
      .replace(/^load centre$/, "load center")
      .replace(/^max\.?\s*lifting height$/, "max lifting height")
      .replace(/^lead-acid battery$/, "lead acid battery");
    const previous = values.get(key);
    if (value) values.set(key, { label, value: previous ? previous.value + " · " + value : value });
  };
  for (const [name, value] of state(compareKey(product)).data?.specs || []) add(name, value);
  if (!values.has("capacity") && product.capacity) add("Capacity", product.capacity);
  return values;
}

function comparePage() {
  const models = pair.map(getProduct);
  const options = choices();
  const cells = models.map((product, i) => {
    const list = options.filter(m => m.id !== pair[1 - i]).map(m =>
      '<option value="' + text(m.id) + '"' + (product?.id === m.id ? " selected" : "") + '>' +
      text(m.model) + '</option>').join("");
    return '<div><label>Model ' + (i + 1) + '<select aria-label="Model ' + (i + 1) + '" data-picker="' + i + '">' +
      (product ? "" : '<option value="">Choose a model</option>') + list + '</select></label>' +
      (product ? '<a data-product href="' + productLink(product) + '">' +
        image(product.image, "compare-photo", "", false) + '<strong>' + modelText(product.model) + '</strong></a>' : "") +
      '</div>';
  });
  const maps = models.map(specsFor);
  const keys = new Set([...maps[0].keys(), ...maps[1].keys()]);
  const rows = [...keys].map(key => {
    const [a, b] = maps.map(specs => specs.get(key));
    const different = a && b && a.value !== b.value;
    return '<section class="measure' + (different ? " different" : "") + '"><h2>' + text((a || b).label) +
      '</h2><div class="pair">' + [a, b].map((entry, i) => '<div><span class="visually-hidden">' +
        text(models[i]?.model || "") + ' </span>' + text(entry?.value || "—") + '</div>').join("") + '</div></section>';
  }).join("");
  const issues = models.map(p => p && state(compareKey(p)).error ?
    '<strong>' + modelText(p.model) + '</strong>' + requestStatus(compareKey(p)) : "").join("");
  return backLink(compareFrom) + heading("Compare models") + '<div class="pair selectors">' + cells.join("") +
    '</div>' + issues + (pairKeys().some(key => state(key).loading) ?
      '<p role="status">Updating specifications…</p>' : "") +
    (models.some(p => !p) ? '<p class="empty">Choose two different models from the catalog.</p>' : "") +
    '<div class="measurements">' + rows + '</div>' +
    '<p class="intro">Red values differ. A dash means no value is available. Check the brochure for variant details.</p>';
}

// Match the website's cache-busting parameter without discarding real version parameters.
const docKey = url => url.replace(/\?rnd=\d+$/, "");

function docSize(bytes) {
  return bytes >= 1048576 ? (bytes / 1048576).toFixed(1) + " MB" : Math.ceil(bytes / 1024) + " KB";
}

function pdfActions(url, model, index, count) {
  const key = docKey(url);
  const item = library.find(entry => docKey(entry.url) === key);
  const suffix = count > 1 ? " " + (index + 1) : "";
  const pending = pdfJobs.has(key);
  const failed = failedDownloads.has(key);
  return '<div class="file-actions"><button type="button" class="button primary" data-pdf="' + text(url) + '">' +
    icon("pdf", 17) + ' Brochure PDF' + suffix + '</button>' +
    (item ? '<a class="button available" href="#downloads">' + icon("check", 16) + ' Offline · ' + docSize(item.size) + '</a>' :
      '<button type="button" class="button" data-download="' + text(url) + '" data-label="' + text(model + suffix) + '"' +
      (pending ? ' disabled' : '') + '>' + icon("download", 17) +
      (pending ? " Saving…" : failed ? " Retry download" : " Save offline") + '</button>') +
    (failed && !item ? '<p class="file-error" role="alert">Could not save. Check your connection and storage, then retry.</p>' : "") +
    '</div>';
}

function downloadPage() {
  const rows = library.map(item => {
    const url = text(item.url);
    const pending = pdfJobs.has(docKey(item.url));
    return '<article class="file-row"><button class="file-open" data-pdf="' + url + '">' + icon("pdf", 23) +
      '<span>' + modelText(item.model) + '<small>PDF · ' + docSize(item.size) + '</small></span></button>' +
      '<button class="button" data-remove="' + url + '" aria-label="Remove ' + text(item.model) + '"' +
      (pending ? ' disabled>Removing…' : '>Remove') + '</button>' +
      (removing === item.url ? '<div class="confirm">Remove this offline copy?<div>' +
        '<button class="button" data-cancel>Cancel</button> <button class="button primary" data-confirm="' +
        url + '">Remove PDF</button></div></div>' : "") + '</article>';
  }).join("");
  const total = library.reduce((sum, item) => sum + item.size, 0);
  return backLink("#saved") + heading("Offline brochures", library.length +
    (library.length === 1 ? " PDF" : " PDFs") + " · " + docSize(total) + " on this device") +
    (libraryError ? '<p class="file-error" role="alert">' + text(libraryError) + '</p>' : "") +
    (rows || '<div class="empty">Open a model and tap Save offline to keep its brochure here.<br>' +
      '<a class="button" href="#products">Browse equipment</a></div>') +
    (rows ? '<p class="body-text">To update a brochure, remove its offline copy and save it again while online.</p>' : "");
}

function editPDF(url, model, remove = false) {
  const key = docKey(url);
  if (pdfJobs.has(key)) return;
  pdfJobs.add(key);
  failedDownloads.delete(key);
  libraryError = "";
  removing = "";
  render(false);
  if (remove) window.ReddotAndroid.removeDownload(url);
  else window.ReddotAndroid.download(url, model);
}

window.brochuresUpdated = (action, url, items, ok) => {
  const key = docKey(url);
  pdfJobs.delete(key);
  if (ok) {
    library = items;
    libraryError = "";
    failedDownloads.delete(key);
    if (action === "save") announcement.textContent = "Brochure saved for offline use.";
    if (action === "remove") announcement.textContent = "Offline copy removed.";
  } else if (action === "save") {
    failedDownloads.add(key);
  } else {
    libraryError = action === "remove" ? "Could not remove this file. Please retry." :
      "Could not read downloads. Reopen the app to retry.";
  }
  if (["saved", "product", "downloads"].includes(route().page)) render(false);
};

function currentPhoto(track) {
  if (!track.clientWidth) return 0;
  return Math.min(track.children.length - 1, Math.max(0, Math.round(track.scrollLeft / track.clientWidth)));
}

function bindGallery() {
  const gallery = screen.querySelector("[data-gallery]");
  if (!gallery) return;
  const track = gallery.querySelector("[data-gallery-track]");
  const thumbs = gallery.querySelectorAll("[data-photo-index]");
  const counter = gallery.querySelector("[data-gallery-count]");
  const previous = gallery.querySelector(".previous");
  const next = gallery.querySelector(".next");
  const updateSelection = () => {
    const active = currentPhoto(track);
    photoPositions.set(gallery.dataset.gallery, active);
    counter.textContent = (active + 1) + " / " + track.children.length;
    previous.disabled = active === 0;
    next.disabled = active === track.children.length - 1;
    thumbs.forEach((thumb, i) => thumb.setAttribute("aria-pressed", String(i === active)));
  };
  track.scrollLeft = (photoPositions.get(gallery.dataset.gallery) || 0) * track.clientWidth;
  updateSelection();
  track.addEventListener("scroll", updateSelection, { passive: true });
}


function render(resetScroll = true) {
  const { page, id } = route();
  const top = screen.scrollTop;
  let section;
  switch (page) {
    case "product": section = productPage(id); break;
    case "saved": section = savedPage(); break;
    case "news": section = newsPage(id); break;
    case "company": section = companyPage(); break;
    case "compare": section = comparePage(); break;
    case "downloads": section = downloadPage(); break;
    case "privacy":
    case "support": section = infoPage(page); break;
    case "updates": section = updatesPage(); break;
    default: section = catalogPage();
  }
  screen.innerHTML = '<div class="content">' + section + "</div>";
  if (page === "product") bindGallery();
  const origin = page === "product" ? productOrigin : page;
  const tab = ({ compare: "products", downloads: "saved", privacy: "company", support: "company" })[origin] || origin;
  nav.innerHTML = Object.entries(tabs).map(([key, title]) =>
    '<a class="tab" href="#' + key + '"' + (key === tab ? ' aria-current="page"' : "") +
    '><span class="nav-icon">' + icon(key, 20) + "</span>" + title + "</a>").join("");
  screen.scrollTop = resetScroll ? 0 : top;
}

function cycleSaved(id) {
  const product = getProduct(id);
  if (!product) return;
  if (saved.has(id)) saved.delete(id);
  else saved.set(id, product);
  announcement.textContent = product.model + (saved.has(id) ? " saved." : " removed from saved models.");
  saveLocally();
  if (route().page === "products") screen.querySelector("#product-list").innerHTML = filteredList();
  else render(false);
}

document.querySelector("#contact-button").addEventListener("click", () => contactDialog.showModal());
document.querySelector("#contact-close").addEventListener("click", () => contactDialog.close());
contactDialog.addEventListener("click", event => {
  if (event.target === contactDialog || event.target.closest("a[href]")) contactDialog.close();
});

document.addEventListener("click", event => {
  const action = event.target.closest("[data-compare], [data-download], [data-remove], [data-cancel], [data-confirm]");
  if (action) {
    const d = action.dataset;
    if ("compare" in d) startCompare(d.compare);
    else if (d.download) editPDF(d.download, d.label);
    else if (d.confirm) editPDF(d.confirm, "", true);
    else {
      removing = d.remove || "";
      render(false);
    }
    return;
  }
  const retry = event.target.closest("[data-retry]");
  if (retry) {
    imageRevision++;
    request(retry.dataset.retry);
    if (route().page === "products") updateCatalog();
    else render(false);
    return;
  }
  const pdf = event.target.closest("[data-pdf]");
  if (pdf) {
    window.ReddotAndroid.brochure(pdf.dataset.pdf);
    return;
  }
  const photo = event.target.closest("[data-photo-index], [data-photo-step]");
  if (photo) {
    const track = photo.closest("[data-gallery]").querySelector("[data-gallery-track]");
    const selected = photo.hasAttribute("data-photo-index") ? Number(photo.dataset.photoIndex) :
      currentPhoto(track) + Number(photo.dataset.photoStep);
    track.scrollLeft = selected * track.clientWidth;
    return;
  }
  const origin = route().page;
  if (event.target.closest("[data-product]")) {
    if (origin === "compare") compareFrom = "#products";
    productOrigin = ["saved", "updates", "compare"].includes(origin) ? origin : "products";
  }
  if (event.target.closest("[data-news]")) newsOrigin = origin === "updates" ? "updates" : "news";
  const bookmark = event.target.closest("[data-save]");
  if (bookmark) cycleSaved(bookmark.dataset.save);
  const chip = event.target.closest("[data-category]");
  if (chip) {
    category = chip.dataset.category;
    updateCatalog();
  }
});

document.addEventListener("change", event => {
  const select = event.target.closest("[data-picker]");
  if (!select) return;
  pair[Number(select.dataset.picker)] = select.value;
  loadPair(true);
  render(false);
});

document.addEventListener("input", event => {
  if (event.target.id !== "search") return;
  query = event.target.value;
  screen.querySelector("#product-list").innerHTML = filteredList();
});

document.addEventListener("error", event => {
  if (event.target instanceof HTMLImageElement && event.target.getAttribute("src")?.startsWith("/media?")) {
    event.target.classList.add("image-failed");
    event.target.alt = "Image unavailable";
    event.target.src = "media/image-unavailable.svg";
  }
}, true);

window.catalogBack = () => {
  if (contactDialog.open) {
    contactDialog.close();
    return true;
  }
  const { page, id } = route();
  if (page === "product") location.hash = productOrigin;
  else if (page === "news" && id) location.hash = newsOrigin;
  else if (page === "compare") location.hash = compareFrom;
  else if (page === "downloads" && removing) { removing = ""; render(false); }
  else if (page === "downloads") location.hash = "saved";
  else if (page === "privacy" || page === "support") location.hash = "company";
  else if (page !== "products") location.hash = "products";
  else return false;
  return true;
};
function checkForUpdates() {
  const products = !state("catalog").loading;
  const articles = !state("news").loading;
  if (products) states.set("catalog", { ...state("catalog"), loading: true, error: "" });
  if (articles) states.set("news", { ...state("news"), loading: true, error: "" });
  if (products || articles) window.ReddotAndroid.checkUpdates(products, articles);
}

window.catalogReopen = () => {
  imageRevision++;
  checkForUpdates();
  window.ReddotAndroid.downloads();
  request(stateKey(route()));
  if (route().page === "compare") pairKeys().forEach(request);
  if (route().page === "products") updateCatalog();
  else render(false);
};
window.openCatalogNotification = () => {
  if (!takeNotification()) return;
  loadRoute(true);
  render();
};
window.addEventListener("hashchange", () => {
  removing = "";
  restorePair();
  loadRoute(true);
  render();
});
window.addEventListener("online", () => {
  imageRevision++;
  const keys = ["catalog", "news", stateKey(route())];
  if (route().page === "compare") keys.push(...pairKeys());
  for (const key of keys) {
    if (key && state(key).error) request(key);
  }
  if (route().page === "products") updateCatalog();
  else render(false);
});
takeNotification();
restorePair();
window.ReddotAndroid.downloads();
checkForUpdates();
loadRoute();
render();
