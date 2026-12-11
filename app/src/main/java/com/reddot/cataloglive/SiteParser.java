package com.reddot.cataloglive;

import java.io.IOException;
import java.net.URI;
import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;

final class SiteParser {
    private static final String PRODUCT_CARD = ".page-main .pro-list > li";
    private static final String NEWS_CARD = ".page-main .newslist > li";
    private static final String PAGER = ".page-main .common-page a[href], .page-main a[rel=next][href]";
    private static final Pattern PRODUCT_ID = Pattern.compile("(?:^|\\s)proid(\\d+)(?:\\s|$)");
    private static final Pattern NEWS_PATH = Pattern.compile("/news/[^/]+-\\d+\\.html");
    private static final Pattern CAPACITY = Pattern.compile("(?i)\\b(capacity)\\s*[:：]?\\s*([0-9][0-9./~–\\- ]*\\s*t)\\b");
    private static final Pattern NAMED_SPEC = Pattern.compile(
            "(?i)^(capacity|fork width|fork length|max\\.?\\s*lifting height|travel speed|lift height|load centre|load center|battery|controller)\\s*[:：]?\\s*(.+)$");
    private static final Pattern TERMS_SPEC = Pattern.compile(
            "(?i)^(.+?)\\s*(lithium battery|lead[- ]acid battery|controller)$");
    private static final Set<String> BLOCKS = new LinkedHashSet<>(java.util.Arrays.asList(
            "div", "p", "li", "br", "h2", "h3", "h4", "section", "article", "tr"));

    interface Pages {
        Document read(String url) throws IOException;
    }

    static final class Listing {
        final JSONArray items;
        final int pages;

        Listing(JSONArray items, int pages) {
            this.items = items;
            this.pages = pages;
        }
    }

    static LinkedHashMap<String, String> categories(Document doc) throws IOException {
        LinkedHashMap<String, String> categories = new LinkedHashMap<>();
        Set<String> uniquePaths = new LinkedHashSet<>();
        for (Element anchor : doc.select("#liproducts ul a[href], .page-container .procate .info a[href]")) {
            String url = PublicSite.contentUrl(doc.location(), anchor.attr("href"));
            if (url.isEmpty()) continue;
            String path = URI.create(url).getPath();
            if (path.isEmpty() || "/".equals(path) || path.matches("/(?:all-products|products)/?") || path.endsWith(".html")) {
                continue;
            }
            String pathKey = path.replaceFirst("/$", "");
            if (!anchor.text().isEmpty() && uniquePaths.add(pathKey)) {
                categories.put(URI.create(url).getRawPath(), anchor.text());
            }
        }
        if (categories.isEmpty()) throw PublicSite.invalid(doc.location(), "Product navigation unavailable");
        return categories;
    }

    static Listing listing(Pages source, String first, boolean news) throws IOException, JSONException {
        ArrayDeque<String> pending = new ArrayDeque<>();
        Set<String> discovered = new LinkedHashSet<>();
        Map<String, JSONObject> records = new LinkedHashMap<>();
        Set<String> detailUrls = new LinkedHashSet<>();
        Set<String> pageSignatures = new LinkedHashSet<>();
        pending.add(first);
        discovered.add(first);
        int pages = 0;
        while (!pending.isEmpty()) {
            String url = pending.removeFirst();
            if (++pages > 100) throw PublicSite.invalid(url, "Pagination limit exceeded");
            Document doc = source.read(url);
            Set<String> current = new LinkedHashSet<>();
            for (Element card : doc.select(news ? NEWS_CARD : PRODUCT_CARD)) {
                JSONObject item = news ? newsCard(doc, card) : productCard(doc, card);
                String detail = item.getString("url");
                current.add(detail);
                if (detailUrls.add(detail)) records.putIfAbsent(item.getString("id"), item);
            }
            if (current.isEmpty()) throw PublicSite.invalid(doc.location(), news ? "News list unavailable" : "Product list unavailable");
            if (!pageSignatures.add(new java.util.TreeSet<>(current).toString())) {
                throw PublicSite.invalid(doc.location(), "A pagination link repeated a page");
            }
            for (Element anchor : doc.select(PAGER)) {
                String next = PublicSite.pageUrl(doc.location(), anchor.attr("href"));
                if (!next.isEmpty() && sameListing(first, next, news) && discovered.add(next)) pending.addLast(next);
            }
        }
        return new Listing(new JSONArray(records.values()), pages);
    }

    private static boolean sameListing(String first, String candidate, boolean news) {
        String path = URI.create(candidate).getPath();
        if (news) return path.matches("/newslist-\\d+/?");
        String root = URI.create(first).getPath().replaceFirst("/$", "");
        return path.equals(root) || path.equals(root + "/")
                || path.matches(Pattern.quote(root) + "(?:/page/|/page[-_]?|/list[-_]?|-|/p|/)\\d+(?:\\.html)?/?");
    }

    private static JSONObject productCard(Document doc, Element card) throws IOException, JSONException {
        Element anchor = card.selectFirst(".pro-info a.title[href]");
        String url = anchor == null ? "" : PublicSite.contentUrl(doc.location(), anchor.attr("href"));
        if (!isProduct(url) || anchor.text().isEmpty()) throw PublicSite.invalid(doc.location(), "Product card structure changed");
        String model = anchor.text();
        Matcher id = PRODUCT_ID.matcher(card.className());
        String intro = text(card, ".pro-info .text");
        Matcher capacity = CAPACITY.matcher(intro);
        return new JSONObject().put("id", id.find() ? "p" + id.group(1) : url)
                .put("url", url).put("model", model).put("capacity", capacity.find() ? capacity.group(2) : "")
                .put("image", image(doc.location(), card.selectFirst(".pro-img img")));
    }

    private static JSONObject newsCard(Document doc, Element card) throws IOException, JSONException {
        Element anchor = card.selectFirst(".info a.title[href]");
        String url = anchor == null ? "" : PublicSite.contentUrl(doc.location(), anchor.attr("href"));
        if (!isNews(url) || anchor.text().isEmpty()) throw PublicSite.invalid(doc.location(), "News card structure changed");
        return new JSONObject().put("id", url).put("url", url).put("title", anchor.text())
                .put("date", text(card, ".info .date"))
                .put("image", image(doc.location(), card.selectFirst("img")));
    }

    static boolean isProduct(String url) {
        URI uri = PublicSite.resolve(PublicSite.ORIGIN, url);
        return PublicSite.official(uri) && uri.getPath().matches("/[^/]+/(?:[^/]+/)*[^/]+\\.html")
                && !uri.getPath().startsWith("/news/") && !uri.getPath().startsWith("/info/");
    }

    static boolean isNews(String url) {
        URI uri = PublicSite.resolve(PublicSite.ORIGIN, url);
        return PublicSite.official(uri) && NEWS_PATH.matcher(uri.getPath()).matches();
    }

    static JSONObject product(Document doc) throws IOException, JSONException {
        String model = text(doc, "h1.prodetails-name");
        Element specs = doc.selectFirst(".prodetails-info .prodetails-text");
        Element description = doc.selectFirst("#tagContent1");
        if (model.isEmpty() || (specs == null && description == null)) {
            throw PublicSite.invalid(doc.location(), "Product detail structure changed");
        }
        JSONArray rows = new JSONArray();
        LinkedHashSet<String> photos = new LinkedHashSet<>();
        LinkedHashSet<String> pdfs = new LinkedHashSet<>();
        String title = "";
        for (String line : lines(specs)) {
            if (line.equalsIgnoreCase(model)) continue;
            Matcher named = NAMED_SPEC.matcher(line);
            Matcher term = TERMS_SPEC.matcher(line);
            if (named.matches()) rows.put(new JSONArray().put(named.group(1)).put(named.group(2)));
            else if (term.matches()) rows.put(new JSONArray().put(term.group(2)).put(term.group(1)));
            else if (title.isEmpty() && rows.length() == 0) title = line;
            else rows.put(new JSONArray().put("").put(line));
        }
        if (rows.length() == 0 && !title.isEmpty()) {
            rows.put(new JSONArray().put("").put(title));
            title = "";
        }
        JSONArray descriptionBlocks = blocks(doc.location(), description);
        for (Element img : doc.select(".prodetails-top .preview-container img, #tagContent1 img")) {
            String src = image(doc.location(), img);
            if (!src.isEmpty()) photos.add(src);
        }
        for (Element anchor : doc.select(".prodetails-info a[href], #tagContent1 a[href]")) {
            String url = PublicSite.mediaUrl(doc.location(), anchor.attr("href"));
            if (!url.isEmpty() && URI.create(url).getPath().toLowerCase(java.util.Locale.ROOT).endsWith(".pdf")) {
                pdfs.add(url);
            }
        }
        if (rows.length() == 0 && descriptionBlocks.length() == 0) {
            throw PublicSite.invalid(doc.location(), "Product specifications unavailable");
        }
        return new JSONObject().put("model", model).put("title", title).put("specs", rows)
                .put("photos", new JSONArray(photos)).put("pdfs", new JSONArray(pdfs))
                .put("description", descriptionBlocks);
    }

    static JSONObject article(Document doc) throws IOException, JSONException {
        String title = text(doc, "h1.newscontent-title");
        JSONArray content = blocks(doc.location(), doc.selectFirst(".newscontent-details"));
        if (title.isEmpty() || content.length() == 0) throw PublicSite.invalid(doc.location(), "News article structure changed");
        JSONArray body = new JSONArray();
        JSONArray cover = null;
        for (int i = 0; i < content.length(); i++) {
            JSONArray block = content.getJSONArray(i);
            if ("text".equals(block.getString(0))) body.put(block);
            else if (cover == null) cover = block;
        }
        return new JSONObject().put("title", title).put("date", text(doc, ".newscontent-date"))
                .put("body", body).put("cover", cover);
    }

    static JSONObject company(Document doc) throws IOException, JSONException {
        JSONArray body = blocks(doc.location(), doc.selectFirst("main article"));
        if (body.length() == 0) throw PublicSite.invalid(doc.location(), "Company profile structure changed");
        return new JSONObject().put("body", body);
    }

    private static String text(Element element, String selector) {
        Element match = element.selectFirst(selector);
        return match == null ? "" : match.text();
    }

    private static String image(String base, Element img) {
        if (img == null) return "";
        for (String attribute : new String[]{"data-src", "data-original", "src"}) {
            String ref = img.attr(attribute);
            String url = PublicSite.mediaUrl(base, ref);
            if (!url.isEmpty() && !url.matches("(?i).*/nopic\\.[^/]+")) return url;
        }
        return "";
    }

    private static Set<String> lines(Element root) {
        StringBuilder text = new StringBuilder();
        if (root != null) walk("", root, text, null);
        Set<String> result = new LinkedHashSet<>();
        for (String raw : text.toString().split("\\n+|•")) {
            String line = clean(raw);
            if (!line.isEmpty()) result.add(line);
        }
        return result;
    }

    private static JSONArray blocks(String url, Element root) {
        JSONArray blocks = new JSONArray();
        StringBuilder text = new StringBuilder();
        if (root != null) walk(url, root, text, blocks);
        flush(text, blocks);
        return blocks;
    }

    private static void walk(String url, Node node, StringBuilder text, JSONArray blocks) {
        if (node instanceof TextNode) {
            text.append(((TextNode) node).getWholeText().replaceAll("\\s+", " "));
            return;
        }
        if (!(node instanceof Element)) return;
        Element element = (Element) node;
        String tag = element.normalName();
        if (tag.matches("script|style|form|template|iframe")) return;
        if ("img".equals(tag) && blocks != null) {
            flush(text, blocks);
            String src = image(url, element);
            if (!src.isEmpty()) blocks.put(new JSONArray().put("image").put(src).put(element.attr("alt")));
            return;
        }
        boolean boundary = BLOCKS.contains(tag);
        if (boundary) boundary(text, blocks);
        for (Node child : node.childNodes()) walk(url, child, text, blocks);
        if ("td".equals(tag) || "th".equals(tag)) text.append("  |  ");
        if (boundary) boundary(text, blocks);
    }

    private static void boundary(StringBuilder text, JSONArray blocks) {
        if (blocks == null) text.append('\n');
        else flush(text, blocks);
    }

    private static void flush(StringBuilder text, JSONArray blocks) {
        String value = clean(text.toString());
        if (blocks != null && !value.isEmpty()) blocks.put(new JSONArray().put("text").put(value));
        text.setLength(0);
    }

    private static String clean(String text) {
        return text.replace('\u00a0', ' ').replaceAll("\\s+", " ").trim().replaceFirst("\\s*\\|$", "");
    }

    private SiteParser() {}
}
