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
import java.util.concurrent.TimeUnit;

@Service
public class OpenAiCheckResponse {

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
        OpenAiCheckResponse.apiKey = configuredApiKey;
    }

    @Value("${openai.model:gpt-4o-mini}")
    public void setModel(String configuredModel) {
        OpenAiCheckResponse.model = configuredModel;
    }

    public static String execPromptGpt(
            String question,
            String answer,
            Chapter chapter
    ) throws IOException {

        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException(
                    "OpenAI API key is missing. Set the OPENAI_API_KEY environment variable."
            );
        }

        if (question == null || question.isBlank()) {
            throw new IllegalArgumentException("The question cannot be empty.");
        }

        if (answer == null || answer.isBlank()) {
            throw new IllegalArgumentException("The answer cannot be empty.");
        }

        if (chapter == null) {
            throw new IllegalArgumentException("The chapter cannot be null.");
        }

        String prompt = """
                Evaluate the student's answer using the chapter content.

                Question:
                %s

                Student answer:
                %s

                Chapter content:
                %s

                Determine how correct and relevant the answer is.

                Return only valid JSON using exactly this structure:

                {
                  "percentage": 0,
                  "correct": false,
                  "feedback": "Short explanation"
                }

                Rules:
                - percentage must be a number between 0 and 100.
                - correct must be true when the answer is sufficiently correct.
                - feedback must briefly explain the evaluation.
                - Do not return Markdown.
                - Do not return any text outside the JSON object.
                """.formatted(
                question,
                answer,
                chapter.toString()
        );

        JsonObject systemMessage = new JsonObject();
        systemMessage.addProperty("role", "system");
        systemMessage.addProperty(
                "content",
                "You are an educational answer evaluator. Return only valid JSON."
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
        requestJson.addProperty("temperature", 0);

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
                throw new IOException("OpenAI returned an empty response.");
            }

            String responseText = responseBody.string();

            if (!response.isSuccessful()) {
                throw new IOException(
                        "OpenAI request failed with status "
                                + response.code()
                                + ": "
                                + responseText
                );
            }

            return responseText;
        }
    }

    public static String extractContent(
            String question,
            String answer,
            Chapter chapter
    ) throws IOException {

        String jsonResponse = execPromptGpt(
                question,
                answer,
                chapter
        );

        Gson gson = new Gson();

        JsonObject rootObject;

        try {
            rootObject = gson.fromJson(
                    jsonResponse,
                    JsonObject.class
            );
        } catch (Exception exception) {
            throw new IOException(
                    "The OpenAI API returned invalid JSON.",
                    exception
            );
        }

        if (!rootObject.has("choices")
                || !rootObject.get("choices").isJsonArray()
                || rootObject.getAsJsonArray("choices").isEmpty()) {
            throw new IOException(
                    "The OpenAI response does not contain any choices."
            );
        }

        JsonObject firstChoice = rootObject
                .getAsJsonArray("choices")
                .get(0)
                .getAsJsonObject();

        if (!firstChoice.has("message")
                || !firstChoice.get("message").isJsonObject()) {
            throw new IOException(
                    "The OpenAI response does not contain a message."
            );
        }

        JsonObject messageObject =
                firstChoice.getAsJsonObject("message");

        if (!messageObject.has("content")
                || messageObject.get("content").isJsonNull()) {
            throw new IOException(
                    "The OpenAI response message does not contain content."
            );
        }

        return messageObject
                .get("content")
                .getAsString();
    }
}