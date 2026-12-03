package com.jadupe.sdk;

import android.app.Activity;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import androidx.browser.customtabs.CustomTabsClient;
import androidx.browser.customtabs.CustomTabsIntent;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.atomic.AtomicBoolean;

/** Android API 21+. Requires INTERNET permission and androidx.browser:browser:1.8.0. */
public final class JaduPe {
    private static final AtomicBoolean PROCESSING = new AtomicBoolean(false);

    private JaduPe() {}

    public interface Callback {
        /** Called on the main thread before opening checkout. This confirms creation only. */
        void onCreated(JSONObject payment);
        /** payment is available when creation succeeded but opening checkout failed. */
        void onError(String message, JSONObject payment);
    }

    public static void checkout(
            Activity activity, String token, JSONObject payload, Callback callback) {
        if (callback == null) {
            throw new IllegalArgumentException("JaduPe callback is required.");
        }
        Handler main = new Handler(Looper.getMainLooper());
        if (activity == null || token == null || token.trim().isEmpty() || payload == null) {
            main.post(() -> callback.onError("Activity, API token and payment details are required.", null));
            return;
        }
        if (!PROCESSING.compareAndSet(false, true)) {
            main.post(() -> callback.onError("A payment request is already in progress.", null));
            return;
        }

        // Snapshot caller-owned data before starting the background request.
        final String requestBody = payload.toString();
        new Thread(() -> {
            JSONObject payment;
            try {
                payment = createPayment(token.trim(), requestBody);
            } catch (Exception error) {
                main.post(() -> {
                    PROCESSING.set(false);
                    callback.onError(error.getMessage(), null);
                });
                return;
            }

            main.post(() -> {
                try {
                    callback.onCreated(payment);
                    if (activity.isFinishing() || activity.isDestroyed()) {
                        throw new IllegalStateException("The checkout activity has closed.");
                    }
                    String browserPackage = CustomTabsClient.getPackageName(activity, null);
                    if (browserPackage == null) {
                        throw new IllegalStateException("Install a browser that supports in-app Custom Tabs.");
                    }
                    CustomTabsIntent tab = new CustomTabsIntent.Builder()
                            .setShowTitle(true)
                            .build();
                    tab.intent.setPackage(browserPackage);
                    tab.launchUrl(activity, Uri.parse(payment.getString("paymentLink")));
                } catch (Exception error) {
                    callback.onError(
                            "Transaction created, but the in-app browser could not open. Ensure a Custom Tabs browser is installed and use the returned paymentLink.",
                            payment);
                } finally {
                    PROCESSING.set(false);
                }
            });
        }, "JaduPeCheckout").start();
    }

    private static JSONObject createPayment(String token, String body) throws Exception {
        HttpURLConnection connection = (HttpURLConnection)
                new URL("https://jadupe.com/api/transactions/create").openConnection();
        try {
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(30000);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("Authorization", "Bearer " + token);
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setRequestProperty("Accept", "application/json");
            connection.setDoOutput(true);
            byte[] bytes = body.getBytes("UTF-8");
            connection.setFixedLengthStreamingMode(bytes.length);
            try (OutputStream output = connection.getOutputStream()) {
                output.write(bytes);
            }

            int status = connection.getResponseCode();
            InputStream stream = status >= 200 && status < 300
                    ? connection.getInputStream() : connection.getErrorStream();
            if (stream == null) {
                throw new IllegalStateException("JaduPe returned an empty response.");
            }
            String response;
            try (InputStream input = stream; ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[4096];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    output.write(buffer, 0, count);
                }
                response = output.toString("UTF-8");
            }
            JSONObject result;
            try {
                result = new JSONObject(response);
            } catch (Exception error) {
                throw new IllegalStateException("JaduPe returned an invalid response.");
            }
            if (status < 200 || status >= 300 || !Boolean.TRUE.equals(result.opt("success"))) {
                throw new IllegalStateException(result.optString("message", "Unable to create payment."));
            }
            JSONObject payment = result.optJSONObject("data");
            if (payment == null || payment.isNull("txnId")) {
                throw new IllegalStateException("JaduPe did not return valid payment details.");
            }
            URL paymentUrl = new URL(payment.getString("paymentLink"));
            if (!"https".equals(paymentUrl.getProtocol()) || paymentUrl.getHost().isEmpty()) {
                throw new IllegalStateException("JaduPe returned an invalid HTTPS payment link.");
            }
            return payment;
        } catch (java.io.IOException error) {
            throw new IllegalStateException(
                    "Unable to receive a response from JaduPe. Check transaction status before retrying.",
                    error);
        } finally {
            connection.disconnect();
        }
    }
}
