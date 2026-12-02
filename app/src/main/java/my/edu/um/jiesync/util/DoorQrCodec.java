package my.edu.um.jiesync.util;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;

import java.util.EnumMap;
import java.util.Map;

/**
 * Encodes, parses, and renders UM JieSync Restroom Entrance Door QR codes (FR2.1).
 *
 * Canonical URI payload (restroom entrance door — Building, Block & Floor;
 * the student then picks the specific Cubicle / Sink / Fixture inside):
 *   jiesync://door?zone=KK10&block=Block%20B&floor=Ground%20Floor
 */
public final class DoorQrCodec {

    public static final String SCHEME = "jiesync";
    public static final String HOST = "door";

    public static final class ParsedDoorQr {
        public final String building;
        public final String block;
        public final String floor;

        public ParsedDoorQr(String building, String block, String floor) {
            this.building = building;
            this.block = block;
            this.floor = floor;
        }

        public String getDisplaySummary() {
            return building + " • " + block + " • " + floor;
        }
    }

    private DoorQrCodec() {}

    @NonNull
    public static String encodePayload(@NonNull String building,
                                       @NonNull String block,
                                       @NonNull String floor) {
        return new Uri.Builder()
                .scheme(SCHEME)
                .authority(HOST)
                .appendQueryParameter("zone", building.trim())
                .appendQueryParameter("block", block.trim())
                .appendQueryParameter("floor", floor.trim())
                .build()
                .toString();
    }

    /**
     * Parses canonical `jiesync://door?zone=...&block=...&floor=...` URIs (ignoring any legacy cubicle param)
     * or pipe/bullet-delimited `Zone|Block|Floor` strings.
     */
    @Nullable
    public static ParsedDoorQr parse(@Nullable String rawContent) {
        if (rawContent == null) return null;
        String trimmed = rawContent.trim();
        if (trimmed.isEmpty()) return null;

        if (trimmed.toLowerCase().startsWith(SCHEME + "://")) {
            try {
                Uri uri = Uri.parse(trimmed);
                String zone = firstNonEmpty(uri.getQueryParameter("zone"), uri.getQueryParameter("building"));
                String block = uri.getQueryParameter("block");
                String floor = uri.getQueryParameter("floor");
                if (notEmpty(zone) && notEmpty(block) && notEmpty(floor)) {
                    return new ParsedDoorQr(zone.trim(), block.trim(), floor.trim());
                }
            } catch (Exception ignored) {
                return null;
            }
        }

        String[] parts = trimmed.contains("|") ? trimmed.split("\\|") : trimmed.split(" • ");
        if (parts.length >= 3
                && notEmpty(parts[0]) && notEmpty(parts[1]) && notEmpty(parts[2])) {
            return new ParsedDoorQr(parts[0].trim(), parts[1].trim(), parts[2].trim());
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
        String payload = encodePayload(building, block, floor);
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
        borderPaint.setColor(Color.parseColor("#10B981"));
        canvas.drawRoundRect(new RectF(20, 20, width - 20, height - 20), 36f, 36f, borderPaint);

        Paint headerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        headerPaint.setColor(Color.parseColor("#0F172A"));
        headerPaint.setTextSize(38f);
        headerPaint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        headerPaint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText("UM JieSync • Restroom QR", width / 2f, 96f, headerPaint);

        Paint subPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        subPaint.setColor(Color.parseColor("#10B981"));
        subPaint.setTextSize(23f);
        subPaint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        subPaint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText("Scan at entrance, then pick cubicle or sink", width / 2f, 136f, subPaint);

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
        canvas.drawText(floor + " • Restroom Entrance", width / 2f, 840f, detailPaint);

        Paint footPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        footPaint.setColor(Color.parseColor("#94A3B8"));
        footPaint.setTextSize(20f);
        footPaint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText("Universiti Malaya • SDG 6 Clean Water & Sanitation", width / 2f, 892f, footPaint);

        return sticker;
    }

    private static boolean notEmpty(@Nullable String s) {
        return s != null && !s.trim().isEmpty();
    }

    @Nullable
    private static String firstNonEmpty(@Nullable String a, @Nullable String b) {
        return notEmpty(a) ? a : b;
    }
}
