package com.shashi.facerecognitionrayneo;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.concurrent.TimeUnit;
import okhttp3.*;

public class NetworkHelper {

    private static final String TAG = "NetworkHelper";
    // 1. Updated Endpoint
    private static final String BACKEND_URL = "https://facesaudi.sevavision.com/match";
//    private static final String BACKEND_URL = "https://sharing-partially-kangaroo.ngrok-free.app/match";

    private final OkHttpClient httpClient;
    private final Handler mainHandler;

    // 2. Updated Callback Interface
    public interface RecognitionCallback {
        void onSuccess(JSONObject personData); // Returns the full data object (name, description, etc.)
        void onNoMatch(); // Specific callback when face is not recognized
        void onFailure(String errorMsg);
    }

    public NetworkHelper(Context context) {
        this.mainHandler = new Handler(Looper.getMainLooper());
        this.httpClient = new OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .build();
    }

    // 3. Updated Method: Removed 'email' parameter
    public void sendBitmap(Bitmap frameBitmap, RecognitionCallback callback) {
        new Thread(() -> {
            try {
                // Convert Bitmap to Byte Array (Faster than saving to File)
                ByteArrayOutputStream stream = new ByteArrayOutputStream();
                frameBitmap.compress(Bitmap.CompressFormat.JPEG, 60, stream);
                byte[] byteArray = stream.toByteArray();

                RequestBody requestBody = new MultipartBody.Builder()
                        .setType(MultipartBody.FORM)
                        // Only "file" is sent now
                        .addFormDataPart("file", "scan.jpg", RequestBody.create(byteArray, MediaType.parse("image/jpeg")))
                        .build();

                Request request = new Request.Builder()
                        .url(BACKEND_URL)
                        .post(requestBody)
                        .addHeader("ngrok-skip-browser-warning", "true")
                        .build();

                httpClient.newCall(request).enqueue(new Callback() {
                    @Override
                    public void onFailure(Call call, IOException e) {
                        Log.e(TAG, "Network failed", e);
                        mainHandler.post(() -> callback.onFailure(e.getMessage()));
                    }

                    @Override
                    public void onResponse(Call call, Response response) throws IOException {
                        try (ResponseBody body = response.body()) {
                            if (response.isSuccessful() && body != null) {
                                parseResponse(body.string(), callback);
                            } else {
                                mainHandler.post(() -> callback.onFailure("Server Error: " + response.code()));
                            }
                        } catch (Exception e) {
                            mainHandler.post(() -> callback.onFailure("Parse Error"));
                        }
                    }
                });
            } catch (Exception e) {
                Log.e(TAG, "Error", e);
                mainHandler.post(() -> callback.onFailure(e.getMessage()));
            }
        }).start();
    }

    // 4. New Parsing Logic for your format
    private void parseResponse(String jsonString, RecognitionCallback callback) {
        try {
            JSONObject json = new JSONObject(jsonString);

            // Check the "matched" boolean
            boolean isMatched = json.optBoolean("matched", false);

            if (isMatched) {
                // Extract the "data" object which contains name, email, description
                JSONObject data = json.optJSONObject("data");
                if (data != null) {
                    mainHandler.post(() -> callback.onSuccess(data));
                } else {
                    mainHandler.post(() -> callback.onFailure("Invalid Data Format"));
                }
            } else {
                // Handle No Match
                mainHandler.post(callback::onNoMatch);
            }
        } catch (Exception e) {
            Log.e(TAG, "JSON Parse Error", e);
            mainHandler.post(() -> callback.onFailure("JSON Error"));
        }
    }
}