package com.thinkoff.tensorfold;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Live price of an index, stock, crypto coin or currency (Yahoo Finance's public chart data, no key). Web search
 * pages lag by hours or days: asked for the Nasdaq on a Monday evening, the search gave Friday's close (Fold8,
 * 14 Dec 2026), while this gave the level of that minute. Offered with web search only (the user chose to let the
 * app go online), and a request carries only the symbol.
 */
final class MarketQuote {
    private MarketQuote() {}

    /** Common names the model or the user says, to the data's symbols. */
    static final Map<String, String> NAMES = new LinkedHashMap<>();
    static {
        String[][] n = {
                {"nasdaq 100", "^NDX"}, {"nasdaq-100", "^NDX"}, {"ndx", "^NDX"}, {"nasdaq composite", "^IXIC"},
                // The model writes the company's symbol when asked for the index (16 Dec 2026); the company goes by its name.
                {"ndaq", "^IXIC"}, {"nasdaq inc", "NDAQ"}, {"nasdaq, inc.", "NDAQ"}, {"nasdaq inc.", "NDAQ"},
                {"nasdaq", "^IXIC"}, {"dow jones", "^DJI"}, {"dow", "^DJI"}, {"s&p 500", "^GSPC"}, {"s&p500", "^GSPC"},
                {"s&p", "^GSPC"}, {"sp500", "^GSPC"}, {"russell 2000", "^RUT"}, {"vix", "^VIX"}, {"dax", "^GDAXI"},
                {"ftse 100", "^FTSE"}, {"ftse", "^FTSE"}, {"cac 40", "^FCHI"}, {"euro stoxx 50", "^STOXX50E"},
                {"nikkei", "^N225"}, {"hang seng", "^HSI"}, {"omx helsinki 25", "^OMXH25"}, {"omxh25", "^OMXH25"},
                {"omx helsinki", "^OMXH25"}, {"omx stockholm 30", "^OMX"}, {"omxs30", "^OMX"},
                {"bitcoin", "BTC-USD"}, {"btc", "BTC-USD"}, {"ethereum", "ETH-USD"}, {"eth", "ETH-USD"},
                {"solana", "SOL-USD"}, {"gold", "GC=F"}, {"silver", "SI=F"}, {"oil", "CL=F"}, {"crude oil", "CL=F"},
                {"brent", "BZ=F"}, {"natural gas", "NG=F"}, {"eur/usd", "EURUSD=X"}, {"euro", "EURUSD=X"},
                {"eurusd", "EURUSD=X"}, {"usd/jpy", "JPY=X"}, {"gbp/usd", "GBPUSD=X"}, {"us 10 year", "^TNX"}};
        for (String[] p : n) NAMES.put(p[0], p[1]);
    }

    /** The symbol for what was asked, or null when it needs the data's own search. */
    static String symbolFor(String asked) {
        if (asked == null) return null;
        String a = asked.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+(index|price|today|now|quote|stock)\\b", "").trim();
        if (NAMES.containsKey(a)) return NAMES.get(a);
        String raw = asked.trim();
        // "apple" and "Apple" are names, "AAPL" is a symbol.
        if (raw.matches("[\\^A-Za-z0-9.=\\-]{1,12}") && !raw.matches("(?=.*[a-z])[A-Za-z]{4,}")) return raw.toUpperCase(Locale.ROOT);
        return null;
    }

    static final class Quote {
        final String symbol, name, currency;
        final double price, previousClose;
        final long timeSec;

        Quote(String symbol, String name, String currency, double price, double previousClose, long timeSec) {
            this.symbol = symbol;
            this.name = name;
            this.currency = currency;
            this.price = price;
            this.previousClose = previousClose;
            this.timeSec = timeSec;
        }
    }

    static Quote readChart(String body) throws Exception {
        JSONObject meta = new JSONObject(body).getJSONObject("chart").getJSONArray("result").getJSONObject(0).getJSONObject("meta");
        String name = meta.optString("shortName", meta.optString("longName", meta.optString("symbol")));
        // A price without its time is refused: stamping it "now" would pass an old price off as current.
        long time = meta.optLong("regularMarketTime", 0);
        if (time <= 0) throw new Exception("no market time");
        double prev = meta.has("previousClose") ? meta.optDouble("previousClose") : meta.optDouble("chartPreviousClose");
        return new Quote(meta.optString("symbol"), name, meta.optString("currency", ""), meta.getDouble("regularMarketPrice"),
                prev, time);
    }

    static String number(double v) {
        return String.format(Locale.US, Math.abs(v) >= 100 ? "%,.2f" : "%,.4f", v);
    }

    /** The tool message: price, its time in the phone's zone, the change since the previous close. */
    static String forModel(Quote q, Date now) {
        SimpleDateFormat at = new SimpleDateFormat("EEEE yyyy-MM-dd HH:mm z", Locale.US);
        StringBuilder b = new StringBuilder("Live quote (Yahoo Finance) for ").append(q.name).append(" (").append(q.symbol)
                .append("): ").append(number(q.price)).append(q.currency.isEmpty() ? "" : " " + q.currency)
                .append(", as of ").append(at.format(new Date(q.timeSec * 1000L))).append('.');
        if (!Double.isNaN(q.previousClose) && q.previousClose > 0) {
            double ch = q.price - q.previousClose;
            b.append(" Previous close ").append(number(q.previousClose)).append(", change ")
                    .append(ch >= 0 ? "+" : "").append(number(ch))
                    .append(String.format(Locale.US, " (%+.2f%%).", 100 * ch / q.previousClose));
        }
        b.append(" It is now ").append(at.format(now)).append(". Give the user this price and the time it is from.");
        return b.toString();
    }

    static String shown(Quote q) {
        SimpleDateFormat hm = new SimpleDateFormat("HH:mm", Locale.US);
        String pct = q.previousClose > 0 ? String.format(Locale.US, " (%+.2f%%)", 100 * (q.price - q.previousClose) / q.previousClose) : "";
        return "📈 " + q.name + " " + number(q.price) + pct + " at " + hm.format(new Date(q.timeSec * 1000L));
    }

    private static String get(String url) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        try {
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(10000);
            conn.setRequestProperty("User-Agent", "Mozilla/5.0");
            int status = conn.getResponseCode();
            if (status != 200) throw new Exception("status " + status);
            try (InputStream in = conn.getInputStream()) {
                ByteArrayOutputStream buf = new ByteArrayOutputStream();
                byte[] chunk = new byte[8192];
                int r;
                while ((r = in.read(chunk)) > 0 && buf.size() < 1 << 20) buf.write(chunk, 0, r);
                return buf.toString("UTF-8");
            }
        } finally {
            conn.disconnect();
        }
    }

    /** The market a spoken line is about, or null. */
    static String symbolIn(String line) {
        String t = " " + line.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}&/]+", " ").trim() + " ";
        String best = null;
        int length = 0;
        for (Map.Entry<String, String> e : NAMES.entrySet()) {
            if (e.getKey().length() > length && t.contains(" " + e.getKey() + " ")) {
                best = e.getValue();
                length = e.getKey().length();
            }
        }
        if (best == null && (t.contains(" market ") || t.contains(" markets ") || t.contains(" stocks "))) best = "^GSPC";
        return best;
    }

    /** The last trading days of one market: what the model is told, and the points for the phone that draws them. */
    static final class Series {
        final String forModel, json;
        Series(String forModel, String json) {
            this.forModel = forModel;
            this.json = json;
        }
    }

    static final int SERIES_DAYS = 15;

    /** As many decimals as number() shows: 1.1762 for the euro. */
    private static double forGraph(double v) {
        double unit = Math.abs(v) >= 100 ? 100 : 10000;
        return Math.round(v * unit) / unit;
    }

    static Series readSeries(String body, Date now) throws Exception {
        Quote q = readChart(body);
        JSONObject r = new JSONObject(body).getJSONObject("chart").getJSONArray("result").getJSONObject(0);
        JSONArray at = r.getJSONArray("timestamp");
        JSONArray close = r.getJSONObject("indicators").getJSONArray("quote").getJSONObject(0).getJSONArray("close");
        SimpleDateFormat day = new SimpleDateFormat("d MMM", Locale.US);
        java.util.List<Object[]> points = new java.util.ArrayList<>();
        for (int i = 0; i < Math.min(at.length(), close.length()); i++) {
            if (!close.isNull(i)) points.add(new Object[] {day.format(new Date(at.getLong(i) * 1000L)), close.getDouble(i)});
        }
        if (points.size() > SERIES_DAYS) points = points.subList(points.size() - SERIES_DAYS, points.size());
        if (points.size() < 3) throw new Exception("too few points");
        JSONArray list = new JSONArray();
        double low = Double.MAX_VALUE, high = -Double.MAX_VALUE;
        for (Object[] p : points) {
            list.put(new JSONArray().put(p[0]).put(forGraph((double) p[1])));
            low = Math.min(low, (double) p[1]);
            high = Math.max(high, (double) p[1]);
        }
        double before = (double) points.get(points.size() - 2)[1], first = (double) points.get(0)[1];
        String text = "Figures fetched just now (Yahoo Finance): " + q.name + " is at " + number(q.price)
                + ", as of " + new SimpleDateFormat("EEEE HH:mm", Locale.US).format(new Date(q.timeSec * 1000L))
                + String.format(Locale.US, ", %+.2f%% since the previous close", 100 * (q.price - before) / before)
                + String.format(Locale.US, " and %+.2f%% since %s", 100 * (q.price - first) / first, points.get(0)[0])
                + ". Lowest close " + number(low) + ", highest " + number(high) + " in these " + points.size() + " trading days.";
        return new Series(text, new JSONObject().put("name", q.name).put("points", list).toString());
    }

    /** Off the main thread; null when it could not be fetched. */
    static Series series(String symbol) {
        try {
            return readSeries(get("https://query1.finance.yahoo.com/v8/finance/chart/" + URLEncoder.encode(symbol, "UTF-8")
                    + "?range=1mo&interval=1d"), new Date());
        } catch (Exception e) {
            android.util.Log.w("LF-F2F", "no figures for " + symbol + ": " + e.getMessage());
            return null;
        }
    }

    private static Quote chart(String symbol) throws Exception {
        return readChart(get("https://query1.finance.yahoo.com/v8/finance/chart/" + URLEncoder.encode(symbol, "UTF-8")
                + "?range=1d&interval=5m"));
    }

    /** One lookup over the network. Call it off the main thread. */
    static AgentTools.Result run(AgentTools.Call c) {
        String asked = c.args.get("symbol");
        if (asked == null) asked = c.args.get("name");
        if (asked == null) asked = c.args.get("query");
        if (asked == null || asked.trim().isEmpty()) return AgentTools.Result.refused("the symbol is empty");
        try {
            String symbol = symbolFor(asked);
            Quote q = null;
            if (symbol != null) {
                try {
                    q = chart(symbol);
                } catch (java.io.IOException e) {
                    throw e;
                } catch (Exception unknown) {   // a name after all, such as "NOKIA"
                }
            }
            if (q == null) {
                JSONArray found = new JSONObject(get("https://query2.finance.yahoo.com/v1/finance/search?quotesCount=1&newsCount=0&q="
                        + URLEncoder.encode(asked.trim(), "UTF-8"))).optJSONArray("quotes");
                if (found == null || found.length() == 0)
                    return new AgentTools.Result("No market symbol matches \"" + asked + "\". Tell the user, or try web_search.",
                            "📈 No quote found for \"" + asked + "\"", true);
                q = chart(found.getJSONObject(0).getString("symbol"));
            }
            return new AgentTools.Result(forModel(q, new Date()), shown(q), true);
        } catch (java.net.SocketTimeoutException e) {
            return new AgentTools.Result("Not done: the market data service did not answer. Tell the user to try again in a moment.",
                    "📈 Quote failed: the market data service did not answer", true);
        } catch (java.io.IOException e) {
            return new AgentTools.Result("Not done: the phone could not reach the market data (no connection). Tell the user.",
                    "📈 Quote failed: no connection", true);
        } catch (Exception e) {
            return new AgentTools.Result("Not done: no live quote for \"" + asked + "\". Tell the user, or try web_search.",
                    "📈 No quote for \"" + asked + "\"", true);
        }
    }
}
