package com.shashi.facerecognitionrayneo;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import okhttp3.*;

public class NetworkHelper {

    private static final String TAG = "NetworkHelper";
    private static final String BACKEND_URL = "https://router.sevavision.com/predict";

    private final OkHttpClient httpClient;
    private final Context context;
    private final Handler mainHandler;

    public interface RecognitionCallback {
        void onSuccess(String resultText);
        void onFailure(String errorMsg);
    }

    public NetworkHelper(Context context) {
        this.context = context;
        this.mainHandler = new Handler(Looper.getMainLooper());
        this.httpClient = new OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .build();
    }

    public void sendBitmap(Bitmap frameBitmap, String email, RecognitionCallback callback) {
        new Thread(() -> {
            File file = null;
            try {
                file = new File(context.getCacheDir(), "frame_" + System.currentTimeMillis() + ".jpg");
                FileOutputStream outputStream = new FileOutputStream(file);
                frameBitmap.compress(Bitmap.CompressFormat.JPEG, 90, outputStream);
                outputStream.close();

                RequestBody requestBody = new MultipartBody.Builder()
                        .setType(MultipartBody.FORM)
                        .addFormDataPart("email", email)
                        .addFormDataPart("file", file.getName(), RequestBody.create(file, MediaType.parse("image/jpeg")))
                        .build();

                Request request = new Request.Builder()
                        .url(BACKEND_URL)
                        .post(requestBody)
                        .addHeader("ngrok-skip-browser-warning", "true")
                        .build();

                File finalFile = file;
                httpClient.newCall(request).enqueue(new Callback() {
                    @Override
                    public void onFailure(Call call, IOException e) {
                        Log.e(TAG, "Network failed", e);
                        if (finalFile.exists()) finalFile.delete();
                        mainHandler.post(() -> callback.onFailure(e.getMessage()));
                    }

                    @Override
                    public void onResponse(Call call, Response response) throws IOException {
                        try (ResponseBody body = response.body()) {
                            if (response.isSuccessful() && body != null) {
                                String result = parseResponse(body.string());
                                mainHandler.post(() -> callback.onSuccess(result));
                            } else {
                                mainHandler.post(() -> callback.onFailure("Error: " + response.code()));
                            }
                        } finally {
                            if (finalFile.exists()) finalFile.delete();
                        }
                    }
                });
            } catch (Exception e) {
                Log.e(TAG, "Error", e);
                mainHandler.post(() -> callback.onFailure(e.getMessage()));
            }
        }).start();
    }

    private String parseResponse(String jsonString) {
        try {
            JSONObject json = new JSONObject(jsonString);
            JSONArray faces = json.getJSONArray("faces");
            List<String> results = new ArrayList<>();
            for (int i = 0; i < faces.length(); i++) {
                JSONObject face = faces.getJSONObject(i);
                String name = face.getString("name");
                if (!name.equals("Unknown")) {
                    results.add(name);
                }
            }
            return results.isEmpty() ? "No Face" : String.join(", ", results);
        } catch (Exception e) {
            return "Parse Error";
        }
    }
}