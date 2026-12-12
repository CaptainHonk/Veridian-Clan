package com.veridian;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import javax.imageio.ImageIO;
import java.util.function.Consumer;
import javax.inject.Inject;
import javax.inject.Singleton;
import lombok.extern.slf4j.Slf4j;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * Talks to the Veridian server. Sent: the character name, the pairing key once paired, and a game
 * screenshot when the player presses Claim (plus, as with any web request, the player's IP address).
 */
@Slf4j
@Singleton
class VeridianClient
{
	static final HttpUrl BASE = HttpUrl.get("https://veridian-panel.doctorhonk.workers.dev/api/plugin/v1/");
	private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");

	private final OkHttpClient http;
	private final Gson gson;

	@Inject
	VeridianClient(OkHttpClient http, Gson gson)
	{
		this.http = http;
		this.gson = gson;
	}

	/** A failed call: what to show, and whether the server no longer knows the pairing key. */
	static class Problem
	{
		final String message;
		final boolean unpaired;

		Problem(String message, boolean unpaired)
		{
			this.message = message;
			this.unpaired = unpaired;
		}
	}

	static class PairResult
	{
		String token;
		String name;
		String rsn;
	}

	static class ClaimStarted
	{
		Integer job;
	}

	static class ClaimStatus
	{
		String status;
		String message;
	}

	// ------------------------------------------------------------------ calls

	/** One character's renown, rank and the open bounties. */
	void lookup(String rsn, String token, Consumer<Lookup> done, Consumer<Problem> failed)
	{
		HttpUrl url = BASE.newBuilder().addPathSegment("player").addQueryParameter("rsn", rsn).build();
		send(withKey(new Request.Builder().url(url), token).build(), Lookup.class, done, failed);
	}

	/** Trades a code from /plugin in Discord for a pairing key. */
	void pair(String code, Consumer<PairResult> done, Consumer<Problem> failed)
	{
		JsonObject body = new JsonObject();
		body.addProperty("code", code);
		Request request = new Request.Builder().url(BASE.resolve("pair"))
			.post(RequestBody.create(JSON, gson.toJson(body))).build();
		send(request, PairResult.class, done, failed);
	}

	/** Forgets the pairing key on the server. Nothing happens when it fails; the plugin forgets it either way. */
	void unpair(String token)
	{
		Request request = withKey(new Request.Builder().url(BASE.resolve("unpair")), token)
			.post(RequestBody.create(JSON, "{}")).build();
		send(request, JsonObject.class, ok -> { }, problem -> { });
	}

	/** Sends a screenshot as the claim for one bounty. */
	void claim(String token, int bounty, String character, byte[] image, String type, Consumer<ClaimStarted> done, Consumer<Problem> failed)
	{
		HttpUrl url = BASE.newBuilder().addPathSegment("claim")
			.addQueryParameter("bounty", String.valueOf(bounty))
			.addQueryParameter("character", character == null ? "" : character)
			.build();
		Request request = withKey(new Request.Builder().url(url), token)
			.post(RequestBody.create(MediaType.parse(type), image)).build();
		send(request, ClaimStarted.class, done, failed);
	}

	/** Where a sent claim is: pending / running until the clan bot has posted it, then done or failed. */
	void claimStatus(String token, int job, Consumer<ClaimStatus> done, Consumer<Problem> failed)
	{
		HttpUrl url = BASE.newBuilder().addPathSegment("claim").addPathSegment(String.valueOf(job)).build();
		send(withKey(new Request.Builder().url(url), token).build(), ClaimStatus.class, done, failed);
	}

	/** The renown card picture for one character. */
	void card(String rsn, String version, Consumer<BufferedImage> done, Consumer<Problem> failed)
	{
		HttpUrl url = BASE.newBuilder().addPathSegment("card")
			.addQueryParameter("rsn", rsn).addQueryParameter("v", version).build();
		http.newCall(new Request.Builder().url(url).build()).enqueue(new Callback()
		{
			@Override
			public void onFailure(Call call, IOException e)
			{
				failed.accept(new Problem("Veridian server unreachable.", false));
			}

			@Override
			public void onResponse(Call call, Response response)
			{
				try (ResponseBody body = response.body())
				{
					BufferedImage image = response.isSuccessful() && body != null
						? ImageIO.read(new ByteArrayInputStream(body.bytes())) : null;
					if (image == null)
					{
						failed.accept(new Problem("No renown card.", false));
						return;
					}
					done.accept(image);
				}
				catch (IOException e)
				{
					failed.accept(new Problem("Renown card unreadable.", false));
				}
			}
		});
	}

	// ------------------------------------------------------------------ plumbing

	private static Request.Builder withKey(Request.Builder b, String token)
	{
		b.header("Accept", "application/json");
		if (token != null && !token.isEmpty())
		{
			b.header("Authorization", "Bearer " + token);
		}
		return b;
	}

	private <T> void send(Request request, Class<T> type, Consumer<T> done, Consumer<Problem> failed)
	{
		http.newCall(request).enqueue(new Callback()
		{
			@Override
			public void onFailure(Call call, IOException e)
			{
				log.debug("Veridian request failed", e);
				failed.accept(new Problem("Veridian server unreachable.", false));
			}

			@Override
			public void onResponse(Call call, Response response)
			{
				try (ResponseBody body = response.body())
				{
					String text = body == null ? "" : body.string();
					if (!response.isSuccessful())
					{
						failed.accept(problemFrom(response.code(), text));
						return;
					}
					T result = gson.fromJson(text, type);
					if (result == null)
					{
						failed.accept(new Problem("Veridian server sent nothing.", false));
						return;
					}
					done.accept(result);
				}
				catch (JsonParseException | IOException e)
				{
					log.debug("Veridian reply unreadable", e);
					failed.accept(new Problem("Veridian server sent something unreadable.", false));
				}
			}
		});
	}

	private Problem problemFrom(int code, String text)
	{
		try
		{
			JsonObject o = gson.fromJson(text, JsonObject.class);
			if (o != null && o.has("error") && o.get("error").isJsonPrimitive())
			{
				boolean unpaired = o.has("unpaired") && o.get("unpaired").isJsonPrimitive() && o.get("unpaired").getAsBoolean();
				return new Problem(o.get("error").getAsString(), unpaired);
			}
		}
		catch (JsonParseException e)
		{
			// fall through
		}
		return new Problem("Veridian server error (" + code + ").", false);
	}
}
