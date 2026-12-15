# AI Code Review

Review pull requests and commits with [Harness](https://github.com/junseokhub/harness), a FastAPI service that runs Ollama, Claude, or OpenAI. This Spring Boot application fetches the diff, sends it to Harness, and posts the review back to the Git provider.

> **Successful requests post real comments**, including reviews that find no defects. To try a model without posting, run `uv run --locked python -m evals.review` in the Harness repository with Ollama running. The evaluation uses six synthetic changes.

## Run locally

### 1. Start Harness

Follow the [Harness setup guide](https://github.com/junseokhub/harness#readme) to start Ollama and Harness. For local inference, set `LOCAL_ONLY=true` in Harness, use a local `OLLAMA_URL`, and disable cloud features on the Ollama server. Choose the model with `OLLAMA_MODEL`.

```sh
curl -fsS http://127.0.0.1:8000/health
```

This checks whether the API is running. The model evaluation above checks inference.

### 2. Test the Java service

Use **JDK 21** and **Gradle 8.14.4**. A fresh clone needs a local Gradle installation because the wrapper JAR is excluded from Git. If you already have `gradle/wrapper/gradle-wrapper.jar`, you can use `./gradlew` in place of `gradle`.

```sh
gradle test
```

The integration test uses a local HTTP server and a mock Git provider. It checks authentication headers, Ollama selection, and delivery of a diff longer than 10,000 characters.

### 3. Configure a Git provider

Create or merge the following settings in `src/main/resources/application.yml`. This file is ignored by Git. The example runs both services on one host and uses GitHub.

```yaml
server:
  address: 127.0.0.1
  port: 8080

harness:
  url: ${HARNESS_URL:http://127.0.0.1:8000}
  key: ${HARNESS_KEY}

git:
  provider:
    github-token: ${GITHUB_TOKEN}

review:
  skip-patterns:
    - "package-lock.json"
```

Set `GITHUB_TOKEN` and `HARNESS_KEY` in the Java process environment. The Git token needs permission to read changes and post comments. Set `HARNESS_KEY` to one of the values in Harness's `HARNESS_API_KEYS`. Java sends it as `X-Harness-Key`. If Harness authentication is disabled, omit the `key` entry.

| `provider_type` | Property under `git.provider` | `repo_name` |
| --- | --- | --- |
| `GITHUB` | `github-token` | `owner/repository` |
| `GITLAB` | `gitlab-token` | `group/project` on GitLab.com |
| `BITBUCKET` | `bitbucket-token` | `workspace/repository` on Bitbucket Cloud |

Configure only the providers you use. The `CODECOMMIT` adapter currently returns file modes instead of patch text, so Harness cannot review its changes.

```sh
gradle bootRun
```

Keep the Java service private. The webhook routes have no inbound authentication. The Harness key protects only the connection from Java to Harness.

## API

Send a JSON request with `Content-Type: application/json`. These routes accept the fields below. If you use a Git provider's native webhook, translate its event payload into this format first.

| POST route | Additional field | Result |
| --- | --- | --- |
| `/api/v1/webhook/pr` | `pr_number` | One review for the pull request or merge request |
| `/api/v1/webhook/commit` | `commit_sha` | One review for the commit |
| `/api/v1/webhook/file/pr` | `pr_number` | One review per included file |
| `/api/v1/webhook/file/commit` | `commit_sha` | One review per included file |

All routes require `provider_type`, `repo_name`, and `llm_provider`. Use `ollama` for local reviews. Choosing `claude` or `openai` sends the diff to the selected external provider when Harness permits it. Keep the provider's API key in Harness.

### Review a pull request

Replace the sample repository and number with a test pull request you can comment on.

```sh
curl -X POST http://127.0.0.1:8080/api/v1/webhook/pr \
  -H 'Content-Type: application/json' \
  -d '{
    "provider_type": "GITHUB",
    "llm_provider": "ollama",
    "repo_name": "owner/repository",
    "pr_number": 42
  }'
```

### Review a commit

Send this body to `POST /api/v1/webhook/commit` with the actual commit SHA.

```json
{
  "provider_type": "GITHUB",
  "llm_provider": "ollama",
  "repo_name": "owner/repository",
  "commit_sha": "<commit-sha>"
}
```

Whole-diff routes return one review object. File routes return an array and apply `review.skip-patterns` before calling Harness. They post comments as each file succeeds, so retrying after a partial failure can duplicate earlier comments.

A review includes `success`, `answer`, `blocked`, `blocked_reason`, and `token_usage`. The `answer` field contains the Markdown comment. A successful review means the check completed, even when it found no defects.

## How it works

1. [GitProviderRegistry](src/main/java/com/junseok/aicodereview/provider/GitProviderRegistry.java) implements the strategy pattern. Spring registers configured providers, and the registry selects one by `provider_type`.
2. The review service fetches the patch. [HarnessClient](src/main/java/com/junseok/aicodereview/harness/HarnessClient.java) sends it as `context` to `POST /api/v1/harness/run` with the topic `코드 리뷰`. Java sends the full patch returned by the provider.
3. Harness groups changes by file, checks each proposed finding against the changed line and quoted code, and asks the model to verify the remaining candidates. It processes up to 144,000 input characters and 24 groups per request. Use the file routes for larger changes.
4. The Git provider posts the answer only when `success` is true. Harness reviews the supplied patch without cloning the repository or running its tests. Cross-file defects and changes omitted by the Git provider can be missed.

## Tech stack

Java 21, Spring Boot 3.5.13, Spring MVC, WebFlux WebClient, Jackson, Lombok, GitHub API for Java, GitLab4J, and AWS SDK for Java.
