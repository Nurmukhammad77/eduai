// Adds search-engine and link-preview tags to every page, and writes
// sitemap.xml + robots.txt. Run it LAST, after the other generators:
//   node tools/apply-seo.mjs public
// Safe to run again: the tags live between <!-- seo --> and <!-- /seo -->.
// When the site moves to its own domain, pass it as the second argument (or change SITE below).
import { readFileSync, readdirSync, writeFileSync } from "node:fs";
import { join } from "node:path";

// The live address. Override: node tools/apply-seo.mjs public https://eduai.uz
const SITE = (process.argv[3] || process.env.SITE_URL || "https://eduai-g0nz.onrender.com").replace(/\/+$/, "");
const dir = process.argv[2] || "public";

// Public pages that search engines should index, in sitemap order.
const PUBLIC = ["index.html", "features.html", "about.html", "signup.html", "login.html", "privacy.html", "terms.html"];

const esc = (s) => s.replace(/&/g, "&amp;").replace(/"/g, "&quot;").replace(/</g, "&lt;");
const urlOf = (file) => (file === "index.html" ? `${SITE}/` : `${SITE}/${file}`);

const today = new Date().toISOString().slice(0, 10);

for (const file of readdirSync(dir).filter((f) => f.endsWith(".html"))) {
  const path = join(dir, file);
  let html = readFileSync(path, "utf8").replace(/\n?\s*<!-- seo -->[\s\S]*?<!-- \/seo -->/, "");
  const title = (html.match(/<title>([^<]*)<\/title>/) || [])[1] || "EDUAI";
  const description = (html.match(/<meta name="description" content="([^"]*)"/) || [])[1] || "";
  const indexable = PUBLIC.includes(file);

  const tags = [
    `<meta name="theme-color" content="#FAF7F2" media="(prefers-color-scheme: light)">`,
    `<meta name="theme-color" content="#101218" media="(prefers-color-scheme: dark)">`,
    `<link rel="apple-touch-icon" href="/assets/apple-touch-icon.png">`,
  ];
  if (indexable) {
    tags.push(
      `<link rel="canonical" href="${urlOf(file)}">`,
      `<meta property="og:type" content="website">`,
      `<meta property="og:site_name" content="EDUAI">`,
      `<meta property="og:locale" content="uz_UZ">`,
      `<meta property="og:url" content="${urlOf(file)}">`,
      `<meta property="og:title" content="${title}">`,
      `<meta property="og:description" content="${description}">`,
      `<meta property="og:image" content="${SITE}/assets/og.png">`,
      `<meta property="og:image:width" content="1200">`,
      `<meta property="og:image:height" content="630">`,
      `<meta property="og:image:alt" content="${esc("EDUAI — shaxsiy AI ustozingiz bilan tezroq o‘rganing")}">`,
      `<meta name="twitter:card" content="summary_large_image">`,
    );
  }
  const block = `\n  <!-- seo -->\n  ${tags.join("\n  ")}\n  <!-- /seo -->`;
  html = html.replace(/(<link rel="icon"[^>]*>)/, `$1${block}`);
  if (!html.includes("<!-- seo -->")) throw new Error(`${file}: no <link rel="icon"> to anchor the tags`);
  writeFileSync(path, html);
}

writeFileSync(
  join(dir, "sitemap.xml"),
  `<?xml version="1.0" encoding="UTF-8"?>
<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
${PUBLIC.map((f) => `  <url><loc>${urlOf(f)}</loc><lastmod>${today}</lastmod></url>`).join("\n")}
</urlset>
`,
);

// App pages are not blocked here: they carry <meta name="robots" content="noindex">,
// which search engines can only see if they are allowed to fetch the page.
writeFileSync(
  join(dir, "robots.txt"),
  `User-agent: *
Disallow: /api/

Sitemap: ${SITE}/sitemap.xml
`,
);

console.log("seo tags, sitemap.xml, robots.txt written");
