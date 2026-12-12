package com.veridian;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import java.io.IOException;
import java.util.function.Consumer;
import javax.inject.Inject;
import javax.inject.Singleton;
import lombok.extern.slf4j.Slf4j;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * Reads one character's renown, rank and the open bounties from the Veridian server. Read only: the only thing
 * sent is the character name in the address (and, as with any web request, the player's IP address).
 */
@Slf4j
@Singleton
class VeridianClient
{
	static final HttpUrl BASE = HttpUrl.get("https://veridian-panel.doctorhonk.workers.dev/api/plugin/v1/player");

	private final OkHttpClient http;
	private final Gson gson;

	@Inject
	VeridianClient(OkHttpClient http, Gson gson)
	{
		this.http = http;
		this.gson = gson;
	}

	/** Looks a character up in the background. Exactly one of the two callbacks runs, off the client thread. */
	void lookup(String rsn, Consumer<Lookup> done, Consumer<String> failed)
	{
		HttpUrl url = BASE.newBuilder().addQueryParameter("rsn", rsn).build();
		Request request = new Request.Builder().url(url).header("Accept", "application/json").build();
		http.newCall(request).enqueue(new Callback()
		{
			@Override
			public void onFailure(Call call, IOException e)
			{
				log.debug("Veridian lookup failed", e);
				failed.accept("Veridian server unreachable.");
			}

			@Override
			public void onResponse(Call call, Response response)
			{
				try (ResponseBody body = response.body())
				{
					if (!response.isSuccessful() || body == null)
					{
						failed.accept("Veridian server error (" + response.code() + ").");
						return;
					}
					Lookup lookup = gson.fromJson(body.charStream(), Lookup.class);
					if (lookup == null)
					{
						failed.accept("Veridian server sent nothing.");
						return;
					}
					done.accept(lookup);
				}
				catch (JsonParseException e)
				{
					log.debug("Veridian lookup unreadable", e);
					failed.accept("Veridian server sent something unreadable.");
				}
			}
		});
	}
}
