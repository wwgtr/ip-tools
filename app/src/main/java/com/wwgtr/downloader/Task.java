package com.wwgtr.downloader;

import com.wwgtr.downloader.core.Download;
import com.wwgtr.downloader.core.Hls;

import org.json.JSONException;
import org.json.JSONObject;

/** One entry of the download list. */
final class Task {
    static final int QUEUED = 0, RUNNING = 1, PAUSED = 2, DONE = 3, ERROR = 4;

    long id, startAt, size = -1, done;
    String url, name = "", cookie = "", agent = "", referer = "", uri = "", path = "", state = "", error = "";
    int connections = 16, status = QUEUED;

    // live values, not saved
    volatile Download engine;
    volatile Hls hls;
    Thread thread;
    long lastDone, speed;

    JSONObject json() throws JSONException {
        return new JSONObject().put("id", id).put("startAt", startAt).put("size", size).put("done", done)
                .put("url", url).put("name", name).put("cookie", cookie).put("agent", agent).put("referer", referer)
                .put("uri", uri).put("path", path).put("state", state).put("error", error)
                .put("connections", connections).put("status", status);
    }

    static Task of(JSONObject j) {
        Task t = new Task();
        t.id = j.optLong("id");
        t.startAt = j.optLong("startAt");
        t.size = j.optLong("size", -1);
        t.done = j.optLong("done");
        t.url = j.optString("url");
        t.name = j.optString("name");
        t.cookie = j.optString("cookie");
        t.agent = j.optString("agent");
        t.referer = j.optString("referer");
        t.uri = j.optString("uri");
        t.path = j.optString("path");
        t.state = j.optString("state");
        t.error = j.optString("error");
        t.connections = j.optInt("connections", 16);
        t.status = j.optInt("status");
        // the app was closed while this one was running
        if (t.status == RUNNING) t.status = QUEUED;
        return t;
    }
}
