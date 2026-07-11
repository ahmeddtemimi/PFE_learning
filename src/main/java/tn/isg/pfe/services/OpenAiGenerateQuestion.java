package tn.isg.pfe.services;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import tn.isg.pfe.entities.Chapter;

import java.io.IOException;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

@Service
public class OpenAiGenerateQuestion {

    private static final MediaType JSON =
            MediaType.parse("application/json; charset=utf-8");

    private static final OkHttpClient CLIENT =
            new OkHttpClient.Builder()
                    .connectTimeout(50, TimeUnit.SECONDS)
                    .readTimeout(50, TimeUnit.SECONDS)
                    .writeTimeout(50, TimeUnit.SECONDS)
                    .build();

    private static String apiKey;
    private static String model;

    @Value("${api.key}")
    public void setApiKey(String configuredApiKey) {
        OpenAiGenerateQuestion.apiKey = configuredApiKey;
    }

    @Value("${openai.model:gpt-4o-mini}")
    public void setModel(String configuredModel) {
        OpenAiGenerateQuestion.model = configuredModel;
    }

    public static String execPromptGpt(
            Optional<Chapter> optionalChapter
    ) throws IOException {

        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException(
                    "The OpenAI API key is missing. "
                            + "Set the OPENAI_API_KEY environment variable."
            );
        }

        if (optionalChapter == null || optionalChapter.isEmpty()) {
            throw new IllegalArgumentException(
                    "A chapter is required to generate questions."
            );
        }

        Chapter chapter = optionalChapter.get();

        String prompt = """
                Generate exactly 7 questions based only on the following chapter:

                %s

                Return only valid JSON using exactly this structure:

                {
                  "questions": [
                    {
                      "question": "First question"
                    },
                    {
                      "question": "Second question"
                    }
                  ]
                }

                Requirements:
                - Generate exactly 7 questions.
                - Questions must be related to the chapter content.
                - Do not include answers.
                - Do not include Markdown.
                - Do not include text outside the JSON object.
                """.formatted(chapter.toString());

        JsonObject systemMessage = new JsonObject();
        systemMessage.addProperty("role", "system");
        systemMessage.addProperty(
                "content",
                "You generate educational questions and return only valid JSON."
        );

        JsonObject userMessage = new JsonObject();
        userMessage.addProperty("role", "user");
        userMessage.addProperty("content", prompt);

        JsonArray messages = new JsonArray();
        messages.add(systemMessage);
        messages.add(userMessage);

        JsonObject requestJson = new JsonObject();
        requestJson.addProperty("model", model);
        requestJson.add("messages", messages);
        requestJson.addProperty("temperature", 0.7);

        RequestBody requestBody = RequestBody.create(
                JSON,
                requestJson.toString()
        );

        Request request = new Request.Builder()
                .url("https://api.openai.com/v1/chat/completions")
                .post(requestBody)
                .addHeader("Content-Type", "application/json")
                .addHeader("Authorization", "Bearer " + apiKey)
                .build();

        try (Response response = CLIENT.newCall(request).execute()) {
            ResponseBody responseBody = response.body();

            if (responseBody == null) {
                throw new IOException(
                        "OpenAI returned an empty response."
                );
            }

            String responseText = responseBody.string();

            if (!response.isSuccessful()) {
                throw new IOException(
                        "OpenAI API request failed with status "
                                + response.code()
                                + ": "
                                + responseText
                );
            }

            return responseText;
        }
    }

    public static String extractContent(
            Optional<Chapter> chapter
    ) throws IOException {

        String jsonResponse = execPromptGpt(chapter);

        Gson gson = new Gson();
        JsonObject rootObject = gson.fromJson(
                jsonResponse,
                JsonObject.class
        );

        if (!rootObject.has("choices")
                || rootObject.getAsJsonArray("choices").isEmpty()) {
            throw new IOException(
                    "The OpenAI response does not contain any choices."
            );
        }

        JsonObject firstChoice = rootObject
                .getAsJsonArray("choices")
                .get(0)
                .getAsJsonObject();

        if (!firstChoice.has("message")) {
            throw new IOException(
                    "The OpenAI response does not contain a message."
            );
        }

        JsonObject messageObject =
                firstChoice.getAsJsonObject("message");

        if (!messageObject.has("content")
                || messageObject.get("content").isJsonNull()) {
            throw new IOException(
                    "The OpenAI response does not contain generated content."
            );
        }

        return messageObject.get("content").getAsString();
    }
}