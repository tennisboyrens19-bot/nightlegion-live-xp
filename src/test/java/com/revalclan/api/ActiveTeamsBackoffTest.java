package com.revalclan.api;

import com.google.gson.Gson;
import okhttp3.*;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Clan chat calls refresh on every line; a refusing relay must not receive a request per line. */
public class ActiveTeamsBackoffTest {
    private final List<Callback> callbacks = new ArrayList<>();
    private final List<Request> requests = new ArrayList<>();

    private RevalApiService service() {
        OkHttpClient http = mock(OkHttpClient.class);
        when(http.newCall(any(Request.class))).thenAnswer(invocation -> {
            Request request = invocation.getArgument(0);
            requests.add(request);
            Call call = mock(Call.class);
            when(call.request()).thenReturn(request);
            doAnswer(enqueue -> { callbacks.add(enqueue.getArgument(0)); return null; }).when(call).enqueue(any());
            return call;
        });
        return new RevalApiService(http, new Gson());
    }

    private void respond(int index, int code, String json) throws Exception {
        Request request = requests.get(index);
        Call call = mock(Call.class);
        callbacks.get(index).onResponse(call, new Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("x")
            .body(ResponseBody.create(MediaType.get("application/json"), json)).build());
    }

    @Test public void burstWhileInFlightSendsOneRequest() {
        RevalApiService api = service();
        for (int i = 0; i < 25; i++) api.fetchActiveTeams(r -> {}, e -> {});
        assertEquals(1, requests.size());
    }

    @Test public void refusalBacksOffInsteadOfRetryingPerChatLine() throws Exception {
        RevalApiService api = service();
        AtomicInteger errors = new AtomicInteger();
        api.fetchActiveTeams(r -> fail("refused"), e -> errors.incrementAndGet());
        respond(0, 403, "{\"status\":\"error\",\"message\":\"Account identity does not match this NightLegion link\"}");
        assertEquals(1, errors.get());
        for (int i = 0; i < 40; i++) api.fetchActiveTeams(r -> fail("no data"), e -> errors.incrementAndGet());
        assertEquals("no new request inside the backoff window", 1, requests.size());
        api.clearCache();
        api.fetchActiveTeams(r -> {}, e -> {});
        assertEquals("a cleared cache (new login/token) retries at once", 2, requests.size());
    }
}
