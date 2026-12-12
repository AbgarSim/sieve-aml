/**
 * Sieve for Google Sheets: screen names against the sanctions lists Sieve collects every night.
 *
 *   =SIEVE(A2)                    one name
 *   =SIEVE(A2:A500, B2:B500, C2:C500)   a whole column, with dates of birth and countries
 *
 * Each name gives one row: verdict (Match, Review or Clear), the listed name it matched, the score,
 * the lists, and a link to the record on Sieve. Matching is Jaro-Winkler on names and aliases, as on
 * the Sieve site; a date of birth or country that contradicts the record turns a Match into a Review.
 * The function reads small public files from the Sieve site (only those the names' words point to)
 * and keeps them in the script cache for six hours. Names are not sent anywhere.
 *
 * Install: Extensions > Apps Script, paste this file, save. MIT licence, https://github.com/AbgarSim/sieve-aml
 */

var SIEVE_SITE = 'https://sieveaml.org/';
var SIEVE_THRESHOLD = 0.88;
var SIEVE_STRONG = 0.95;
var SIEVE_CACHE_SECONDS = 6 * 60 * 60;
var SIEVE_COLUMNS = ['Verdict', 'Listed name', 'Score', 'Lists', 'Record'];

/**
 * Screens names against the sanctions lists. Returns one row per name: verdict, listed name, score, lists, link.
 *
 * @param {string|Array<Array<string>>} name A name, or a column of names.
 * @param {string|Array<Array<string>>} [dob] Date of birth (YYYY-MM-DD, a year, or a date cell), or a column of them.
 * @param {string|Array<Array<string>>} [country] Two-letter country code, or a column of them.
 * @param {number} [threshold] Lowest name score to report, 0.80 to 1. Default 0.88.
 * @return Verdict, listed name, score, lists and link for each name.
 * @customfunction
 */
function SIEVE(name, dob, country, threshold) {
  var names = sieveColumn_(name), dobs = sieveColumn_(dob), countries = sieveColumn_(country);
  var t = Number(threshold) > 0 ? Math.min(1, Math.max(0.8, Number(threshold))) : SIEVE_THRESHOLD;
  var queries = names.map(function (n) { return sieveNorm_(n); });
  var buckets = {};
  queries.forEach(function (q) { sieveBucketsOf_(q).forEach(function (b) { buckets[b] = true; }); });
  var rows = sieveFetch_(Object.keys(buckets));
  return names.map(function (n, i) {
    if (!queries[i]) return ['', '', '', '', ''];
    return sieveScreen_(queries[i], dobs[i], countries[i], t, rows);
  });
}

/**
 * The column headings for SIEVE's output, to put above it.
 * @return Verdict, Listed name, Score, Lists, Record.
 * @customfunction
 */
function SIEVE_HEADER() { return [SIEVE_COLUMNS]; }

function sieveColumn_(v) {
  if (Array.isArray(v)) return v.map(function (r) { return sieveText_(Array.isArray(r) ? r[0] : r); });
  return [sieveText_(v)];
}
function sieveText_(v) {
  if (v === null || v === undefined) return '';
  if (Object.prototype.toString.call(v) === '[object Date]') return v.getFullYear() + '-' + ('0' + (v.getMonth() + 1)).slice(-2) + '-' + ('0' + v.getDate()).slice(-2);
  return String(v).trim();
}
function sieveNorm_(s) {
  return String(s || '').normalize('NFD').replace(/[̀-ͯ]/g, '').toLowerCase().replace(/[^\p{L}\p{N}\s]/gu, ' ').replace(/\s+/g, ' ').trim();
}
function sieveBucketsOf_(q) {
  var seen = {};
  q.split(' ').forEach(function (w) { if (w.length >= 2 && /^[a-z0-9]{2}/.test(w)) seen[/^[a-z0-9]{3}/.test(w) ? w.slice(0, 3) : w.slice(0, 2)] = true; });
  return Object.keys(seen);
}

/** Rows of the lookup files for the given buckets, from the cache or the site. */
function sieveFetch_(keys) {
  var cache = CacheService.getScriptCache();
  var cached = keys.length ? cache.getAll(keys.map(function (k) { return 'sieve:' + k; })) : {};
  var out = {}, missing = [];
  keys.forEach(function (k) { var c = cached['sieve:' + k]; if (c) out[k] = JSON.parse(c); else missing.push(k); });
  if (missing.length) {
    var res = UrlFetchApp.fetchAll(missing.map(function (k) { return { url: SIEVE_SITE + 'data/lookup/' + k + '.json', muteHttpExceptions: true }; }));
    res.forEach(function (r, i) {
      var k = missing[i], code = r.getResponseCode();
      if (code === 404) { out[k] = []; return; }
      if (code !== 200) throw new Error('Sieve lookup file ' + k + ' could not be read (HTTP ' + code + ')');
      var text = r.getContentText();
      out[k] = JSON.parse(text);
      if (text.length < 95000) { try { cache.put('sieve:' + k, text, SIEVE_CACHE_SECONDS); } catch (e) { /* too large to cache */ } }
    });
  }
  return out;
}

/** One name against the rows its words point to. */
function sieveScreen_(q, dob, country, threshold, rows) {
  var qt = q.split(' ');
  var seen = {}, hits = [];
  sieveBucketsOf_(q).forEach(function (b) {
    (rows[b] || []).forEach(function (r) {
      if (seen[r[0]]) return;
      seen[r[0]] = true;
      var best = 0, bestName = r[1];
      [r[1]].concat(r[2] || []).forEach(function (n) {
        var nn = sieveNorm_(n), s = sieveJw_(q, nn);
        if (nn.indexOf(q) >= 0) s = Math.max(s, 0.92 + Math.min(0.08, (q.length / nn.length) * 0.08));
        var words = nn.split(' '), tok = 0;
        qt.forEach(function (t) { var m = 0; words.forEach(function (w) { m = Math.max(m, sieveJw_(t, w)); }); tok += m; });
        s = Math.max(s, (tok / qt.length) * 0.98);
        if (s > best) { best = s; bestName = n; }
      });
      if (best >= threshold) hits.push({ r: r, s: best, name: bestName });
    });
  });
  if (!hits.length) return ['Clear', '', '', '', ''];
  hits.sort(function (a, b) { return b.s - a.s; });
  var top = hits[0], key = sieveNorm_(top.r[1]);
  var lists = [];
  hits.forEach(function (h) { if (sieveNorm_(h.r[1]) === key && lists.indexOf(h.r[6]) < 0) lists.push(h.r[6]); });
  var notes = sieveFacts_(top.r, dob, country);
  var verdict = top.s >= SIEVE_STRONG && !notes.length ? 'Match' : 'Review';
  var id = top.r[0].slice(top.r[0].indexOf('/') + 1);
  var link = SIEVE_SITE + '#/entity/' + top.r[6] + '/' + encodeURIComponent(id);
  return [verdict + (notes.length ? ' (' + notes.join(', ') + ')' : ''), top.r[1], Math.round(top.s * 100) / 100, lists.join(', '), link];
}

/** Facts given that contradict the record: a different birth year, or a country the record does not name. */
function sieveFacts_(r, dob, country) {
  var notes = [];
  var year = (String(dob || '').match(/\b(1[89]\d\d|20\d\d)\b/) || [])[1];
  if (year && (r[5] || []).length && !(r[5] || []).some(function (d) { return String(d).slice(0, 4) === year; })) notes.push('born ' + (r[5] || [])[0].slice(0, 4));
  var cc = String(country || '').trim().toUpperCase();
  if (/^[A-Z]{2}$/.test(cc) && (r[4] || []).length && (r[4] || []).indexOf(cc) < 0) notes.push('country ' + r[4].join('/'));
  return notes;
}

/** Jaro-Winkler similarity, as dev.sieve.match.JaroWinkler and the Sieve site. */
function sieveJw_(a, b) {
  if (a === b) return 1;
  var la = a.length, lb = b.length;
  if (!la || !lb) return 0;
  var md = Math.max(0, Math.floor(Math.max(la, lb) / 2) - 1), ma = [], mb = [], m = 0, i, j;
  for (i = 0; i < la; i++) {
    for (j = Math.max(0, i - md); j < Math.min(lb, i + md + 1); j++) if (!mb[j] && a[i] === b[j]) { ma[i] = mb[j] = true; m++; break; }
  }
  if (!m) return 0;
  var t = 0, k = 0;
  for (i = 0; i < la; i++) if (ma[i]) { while (!mb[k]) k++; if (a[i] !== b[k]) t++; k++; }
  var jw = (m / la + m / lb + (m - t / 2) / m) / 3, p = 0;
  while (p < 4 && a[p] === b[p]) p++;
  return jw + p * 0.1 * (1 - jw);
}
