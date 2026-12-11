package my.edu.um.jiesync.util;

import my.edu.um.jiesync.data.PhotoStore;
import java.util.concurrent.TimeUnit;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.android.gms.tasks.Tasks;
import android.util.Base64;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Lightweight, thread-safe image loader backed by an in-memory LruCache,
 * disk cache (cacheDir/http_images), and a bounded 3-thread executor.
 * Supports Base64 data:image/* URIs, http/https URLs and "fsphoto://{id}" references to
 * ticketPhotos/{id} documents (KI-03), which are fetched on demand and cached on disk.
 */
public final class RemoteImageLoader {

    private static final int MAX_MEM_CACHE_BYTES = 12 * 1024 * 1024;
    private static final String DISK_CACHE_DIR = "http_images";

    private static final ExecutorService EXECUTOR = Executors.newFixedThreadPool(3);
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());

    private static final LruCache<String, Bitmap> MEMORY_CACHE;

    static {
        int eighthHeap = (int) (Runtime.getRuntime().maxMemory() / 8L);
        int cacheSize = Math.max(1024 * 1024, Math.min(MAX_MEM_CACHE_BYTES, eighthHeap));
        MEMORY_CACHE = new LruCache<String, Bitmap>(cacheSize) {
            @Override
            protected int sizeOf(@NonNull String key, @NonNull Bitmap value) {
                return value.getAllocationByteCount();
            }
        };
    }

    private RemoteImageLoader() {
    }

    public static void load(@NonNull Context context,
                            @Nullable String urlOrDataUri,
                            @NonNull ImageView target,
                            @DrawableRes int fallbackRes) {
        load(context, urlOrDataUri, target, fallbackRes, null);
    }

    /**
     * Same as {@link #load(Context, String, ImageView, int)}; onFailure runs on the main thread when the
     * photo cannot be loaded (bad URL, 404, no read permission) and the view still shows that photo's slot.
     */
    public static void load(@NonNull Context context,
                            @Nullable String urlOrDataUri,
                            @NonNull ImageView target,
                            @DrawableRes int fallbackRes,
                            @Nullable Runnable onFailure) {
        if (urlOrDataUri == null || urlOrDataUri.trim().isEmpty()) {
            target.setTag(null);
            target.setImageResource(fallbackRes);
            return;
        }

        final String key = urlOrDataUri.trim();
        target.setTag(key);

        Bitmap cached = MEMORY_CACHE.get(key);
        if (cached != null && !cached.isRecycled()) {
            target.setImageBitmap(cached);
            return;
        }

        target.setImageResource(fallbackRes);

        final boolean isDataUri = key.startsWith("data:image/");
        final boolean isHttp = key.startsWith("http://") || key.startsWith("https://");
        final boolean isPhotoRef = PhotoStore.isRef(key);
        if (!isDataUri && !isHttp && !isPhotoRef) {
            if (onFailure != null) onFailure.run();
            return;
        }

        final Context appContext = context.getApplicationContext();
        EXECUTOR.execute(() -> {
            Bitmap loaded = MEMORY_CACHE.get(key);
            if (loaded == null || loaded.isRecycled()) {
                if (isDataUri) {
                    loaded = ImageCompressor.decodeDataUri(key);
                } else if (isPhotoRef) {
                    loaded = loadFromDiskOrFirestore(appContext, key);
                } else {
                    loaded = loadFromDiskOrNetwork(appContext, key);
                }
                if (loaded != null) {
                    MEMORY_CACHE.put(key, loaded);
                }
            }

            if (loaded == null) {
                if (onFailure != null) {
                    MAIN_HANDLER.post(() -> {
                        if (key.equals(target.getTag())) onFailure.run();
                    });
                }
                return;
            }

            final Bitmap finalBitmap = loaded;
            MAIN_HANDLER.post(() -> {
                Object currentTag = target.getTag();
                if (key.equals(currentTag)) {
                    target.setImageBitmap(finalBitmap);
                }
            });
        });
    }

    @Nullable
    private static Bitmap loadFromDiskOrNetwork(@NonNull Context context, @NonNull String urlStr) {
        File cacheDir = new File(context.getCacheDir(), DISK_CACHE_DIR);
        if (!cacheDir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            cacheDir.mkdirs();
        }
        File diskFile = new File(cacheDir, sha256Hex(urlStr));

        if (diskFile.exists() && diskFile.length() > 0) {
            Bitmap fromDisk = BitmapFactory.decodeFile(diskFile.getAbsolutePath());
            if (fromDisk != null) {
                return fromDisk;
            }
            //noinspection ResultOfMethodCallIgnored
            diskFile.delete();
        }

        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(8000);
            conn.setInstanceFollowRedirects(true);
            conn.setDoInput(true);
            conn.connect();

            if (conn.getResponseCode() < 200 || conn.getResponseCode() >= 300) {
                return null;
            }

            byte[] bytes;
            try (InputStream is = conn.getInputStream();
                 ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = is.read(buf)) != -1) {
                    baos.write(buf, 0, n);
                }
                bytes = baos.toByteArray();
            }

            Bitmap bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
            if (bmp != null) {
                writeBytesSafely(diskFile, bytes);
            }
            return bmp;
        } catch (Exception ignored) {
            return null;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    @Nullable
    private static Bitmap loadFromDiskOrFirestore(@NonNull Context context, @NonNull String ref) {
        File cacheDir = new File(context.getCacheDir(), DISK_CACHE_DIR);
        if (!cacheDir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            cacheDir.mkdirs();
        }
        File diskFile = new File(cacheDir, sha256Hex(ref));
        if (diskFile.exists() && diskFile.length() > 0) {
            Bitmap fromDisk = BitmapFactory.decodeFile(diskFile.getAbsolutePath());
            if (fromDisk != null) return fromDisk;
            //noinspection ResultOfMethodCallIgnored
            diskFile.delete();
        }
        try {
            DocumentSnapshot doc = Tasks.await(FirebaseFirestore.getInstance()
                    .collection(PhotoStore.COLLECTION).document(PhotoStore.idOf(ref)).get(), 10, TimeUnit.SECONDS);
            String dataUri = doc != null ? doc.getString("dataUri") : null;
            if (dataUri == null) return null;
            int comma = dataUri.indexOf(',');
            if (comma < 0) return null;
            byte[] bytes = Base64.decode(dataUri.substring(comma + 1), Base64.DEFAULT);
            Bitmap bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
            if (bmp != null) writeBytesSafely(diskFile, bytes);
            return bmp;
        } catch (Exception e) {
            return null;
        }
    }

    private static void writeBytesSafely(@NonNull File target, @NonNull byte[] bytes) {
        File tmp = new File(target.getParentFile(), target.getName() + ".tmp");
        try (FileOutputStream fos = new FileOutputStream(tmp)) {
            fos.write(bytes);
            fos.flush();
            if (!tmp.renameTo(target)) {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            }
        } catch (Exception ignored) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
        }
    }

    @NonNull
    private static String sha256Hex(@NonNull String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(input.hashCode());
        }
    }
}
