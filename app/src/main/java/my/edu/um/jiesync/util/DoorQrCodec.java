package my.edu.um.jiesync.util;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import my.edu.um.jiesync.BuildConfig;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;

/**
 * Encodes, parses, and renders UM JieSync Restroom Entrance Door QR codes (FR2.1).
 *
 * Canonical URI payload. There is one sticker per floor, carrying Building, Block & Floor. Older cubicle
 * stickers (KI-05) also carry a stall; they still parse, but the report screen ignores the stall:
 *   jiesync://door?zone=KK10&block=Block%20B&floor=Ground%20Floor
 *   jiesync://door?zone=KK10&block=Block%20B&floor=Ground%20Floor&stall=Male%20Cubicle%201
 */
public final class DoorQrCodec {

    public static final String SCHEME = "jiesync";
    public static final String HOST = "door";
    /** Path of the web link printed on stickers: https://{@code DOOR_LINK_HOST}/door?... */
    public static final String WEB_PATH = "/door";

    public static final class ParsedDoorQr {
        public final String building;
        public final String block;
        public final String floor;
        /** Cubicle / fixture, or null for an entrance sticker. */
        @Nullable
        public final String stall;

        public ParsedDoorQr(String building, String block, String floor) {
            this(building, block, floor, null);
        }

        public ParsedDoorQr(String building, String block, String floor, @Nullable String stall) {
            this.building = building;
            this.block = block;
            this.floor = floor;
            this.stall = notEmpty(stall) ? stall.trim() : null;
        }

        public boolean hasStall() {
            return stall != null;
        }

        public String getDisplaySummary() {
            return building + " • " + block + " • " + floor + (stall != null ? " • " + stall : "");
        }
    }

    private DoorQrCodec() {}

    @NonNull
    public static String encodePayload(@NonNull String building,
                                       @NonNull String block,
                                       @NonNull String floor) {
        return encodePayload(building, block, floor, null);
    }

    @NonNull
    public static String encodePayload(@NonNull String building,
                                       @NonNull String block,
                                       @NonNull String floor,
                                       @Nullable String stall) {
        // Plain-Java encoding (no android.net.Uri) so the codec can be unit-tested on the JVM.
        // An https link (not jiesync://) so any phone camera / Google Lens opens it: Android then
        // hands it to the app (verified App Link), or the web page offers "Open in JieSync".
        StringBuilder sb = new StringBuilder("https://").append(BuildConfig.DOOR_LINK_HOST).append(WEB_PATH)
                .append("?zone=").append(encode(building.trim()))
                .append("&block=").append(encode(block.trim()))
                .append("&floor=").append(encode(floor.trim()));
        if (notEmpty(stall)) {
            sb.append("&stall=").append(encode(stall.trim()));
        }
        return sb.toString();
    }

    /**
     * Parses canonical `jiesync://door?zone=...&block=...&floor=...[&stall=...]` URIs
     * or pipe/bullet-delimited `Zone|Block|Floor[|Cubicle]` strings.
     */
    @Nullable
    public static ParsedDoorQr parse(@Nullable String rawContent) {
        if (rawContent == null) return null;
        String trimmed = rawContent.trim();
        if (trimmed.isEmpty()) return null;

        if (trimmed.toLowerCase().startsWith(SCHEME + "://") || isWebDoorLink(trimmed)) {
            try {
                Map<String, String> query = parseQuery(trimmed);
                String zone = firstNonEmpty(query.get("zone"), query.get("building"));
                String block = query.get("block");
                String floor = query.get("floor");
                String stall = firstNonEmpty(query.get("stall"), query.get("cubicle"));
                if (notEmpty(zone) && notEmpty(block) && notEmpty(floor)) {
                    return new ParsedDoorQr(zone.trim(), block.trim(), floor.trim(), stall);
                }
            } catch (Exception ignored) {
                return null;
            }
        }

        String[] parts = trimmed.contains("|") ? trimmed.split("\\|") : trimmed.split(" • ");
        if (parts.length >= 3
                && notEmpty(parts[0]) && notEmpty(parts[1]) && notEmpty(parts[2])) {
            return new ParsedDoorQr(parts[0].trim(), parts[1].trim(), parts[2].trim(),
                    parts.length >= 4 ? parts[3] : null);
        }
        return null;
    }

    @Nullable
    public static Bitmap generateQrBitmap(@NonNull String payload, int sizePx) {
        try {
            Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
            hints.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M);
            hints.put(EncodeHintType.MARGIN, 2);
            hints.put(EncodeHintType.CHARACTER_SET, "UTF-8");

            BitMatrix matrix = new QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, sizePx, sizePx, hints);
            int w = matrix.getWidth();
            int h = matrix.getHeight();
            int[] pixels = new int[w * h];
            for (int y = 0; y < h; y++) {
                int offset = y * w;
                for (int x = 0; x < w; x++) {
                    pixels[offset + x] = matrix.get(x, y) ? Color.parseColor("#0F172A") : Color.WHITE;
                }
            }
            Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            bmp.setPixels(pixels, 0, w, 0, 0, w, h);
            return bmp;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Renders a printable UM JieSync Restroom Entrance Door QR Sticker (Building + Block + Floor).
     */
    @Nullable
    public static Bitmap renderDoorSticker(@NonNull String building,
                                           @NonNull String block,
                                           @NonNull String floor) {
        return renderDoorSticker(building, block, floor, null);
    }

    /** Cubicle sticker when {@code stall} is set; entrance sticker otherwise. */
    @Nullable
    public static Bitmap renderDoorSticker(@NonNull String building,
                                           @NonNull String block,
                                           @NonNull String floor,
                                           @Nullable String stall) {
        boolean cubicleSticker = notEmpty(stall);
        String payload = encodePayload(building, block, floor, stall);
        Bitmap qr = generateQrBitmap(payload, 560);
        if (qr == null) return null;

        int width = 760;
        int height = 940;
        Bitmap sticker = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(sticker);
        canvas.drawColor(Color.WHITE);

        Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(6f);
        borderPaint.setColor(Color.parseColor("#047857")); // KI-14: AA-contrast emerald
        canvas.drawRoundRect(new RectF(20, 20, width - 20, height - 20), 36f, 36f, borderPaint);

        Paint headerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        headerPaint.setColor(Color.parseColor("#0F172A"));
        headerPaint.setTextSize(38f);
        headerPaint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        headerPaint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText("UM JieSync • Restroom QR", width / 2f, 96f, headerPaint);

        Paint subPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        subPaint.setColor(Color.parseColor("#047857"));
        subPaint.setTextSize(23f);
        subPaint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        subPaint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText(cubicleSticker ? "Scan to report a problem with this fixture"
                : "Scan to report a restroom problem on this floor", width / 2f, 136f, subPaint);

        int qrLeft = (width - qr.getWidth()) / 2;
        int qrTop = 166;
        canvas.drawBitmap(qr, qrLeft, qrTop, null);
        qr.recycle();

        Paint locPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        locPaint.setColor(Color.parseColor("#0F172A"));
        locPaint.setTextSize(32f);
        locPaint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        locPaint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText(building + " • " + block, width / 2f, 796f, locPaint);

        Paint detailPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        detailPaint.setColor(Color.parseColor("#475569"));
        detailPaint.setTextSize(26f);
        detailPaint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText(floor + " • " + (cubicleSticker ? stall.trim() : "Restroom"), width / 2f, 840f, detailPaint);

        Paint footPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        footPaint.setColor(Color.parseColor("#94A3B8"));
        footPaint.setTextSize(20f);
        footPaint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText("Universiti Malaya • SDG 6 Clean Water & Sanitation", width / 2f, 892f, footPaint);

        return sticker;
    }

    @NonNull
    private static String encode(@NonNull String value) {
        try {
            return URLEncoder.encode(value, "UTF-8").replace("+", "%20");
        } catch (UnsupportedEncodingException e) {
            return value;
        }
    }

    /** https://any-host/door?... (the sticker link), so stickers from another project's site still parse. */
    private static boolean isWebDoorLink(@NonNull String s) {
        String lower = s.toLowerCase();
        if (!lower.startsWith("https://") && !lower.startsWith("http://")) return false;
        int pathStart = lower.indexOf('/', lower.indexOf("://") + 3);
        if (pathStart < 0) return false;
        int q = lower.indexOf('?', pathStart);
        String path = q >= 0 ? lower.substring(pathStart, q) : lower.substring(pathStart);
        return path.equals(WEB_PATH) || path.equals(WEB_PATH + "/") || path.equals(WEB_PATH + ".html");
    }

    /** Query parameters of a jiesync:// or https://.../door URI; accepts %20 and + for spaces. */
    @NonNull
    static Map<String, String> parseQuery(@NonNull String uri) throws UnsupportedEncodingException {
        Map<String, String> out = new HashMap<>();
        int q = uri.indexOf('?');
        if (q < 0) return out;
        String query = uri.substring(q + 1);
        int hash = query.indexOf('#');
        if (hash >= 0) query = query.substring(0, hash);
        for (String pair : query.split("&")) {
            if (pair.isEmpty()) continue;
            int eq = pair.indexOf('=');
            String key = URLDecoder.decode(eq >= 0 ? pair.substring(0, eq) : pair, "UTF-8");
            String value = eq >= 0 ? URLDecoder.decode(pair.substring(eq + 1), "UTF-8") : "";
            if (!out.containsKey(key)) out.put(key, value);
        }
        return out;
    }

    private static boolean notEmpty(@Nullable String s) {
        return s != null && !s.trim().isEmpty();
    }

    @Nullable
    private static String firstNonEmpty(@Nullable String a, @Nullable String b) {
        return notEmpty(a) ? a : b;
    }
}
