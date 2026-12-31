package mindustrytool.services;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import mindustrytool.services.auth.AuthProvider;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import solim.test.ArcTestEnv;

class RequestTest extends ArcTestEnv {

	private static HttpServer server;
	private static int serverPort;
	private static final AtomicInteger retryTransientCalls = new AtomicInteger();
	private static final AtomicInteger retry503Calls = new AtomicInteger();
	private static final AtomicInteger retry404Calls = new AtomicInteger();
	private static final AtomicInteger post500Calls = new AtomicInteger();
	private static final AtomicInteger postRetryCalls = new AtomicInteger();
	private static final AtomicInteger noRetryCalls = new AtomicInteger();

	@BeforeAll
	static void startServer() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/test-get", new HttpHandler() {
			@Override
			public void handle(HttpExchange exchange) throws IOException {
				byte[] response = "hello world".getBytes(StandardCharsets.UTF_8);
				exchange.getResponseHeaders().set("Content-Type", "text/plain");
				exchange.getResponseHeaders().set("X-Custom-Header", "test-val");
				exchange.sendResponseHeaders(200, response.length);
				try (OutputStream os = exchange.getResponseBody()) {
					os.write(response);
				}
			}
		});
		server.createContext("/test-post", new HttpHandler() {
			@Override
			public void handle(HttpExchange exchange) throws IOException {
				byte[] reqBytes = Request.readAllBytes(exchange.getRequestBody());
				String body = new String(reqBytes, StandardCharsets.UTF_8);
				String auth = exchange.getRequestHeaders().getFirst("Authorization");
				String echo = "echo:" + body + "|auth:" + auth;
				byte[] response = echo.getBytes(StandardCharsets.UTF_8);
				exchange.getResponseHeaders().set("Content-Type", "text/plain");
				exchange.sendResponseHeaders(200, response.length);
				try (OutputStream os = exchange.getResponseBody()) {
					os.write(response);
				}
			}
		});
		server.createContext("/test-lines", new HttpHandler() {
			@Override
			public void handle(HttpExchange exchange) throws IOException {
				byte[] response = "line1\nline2\nline3".getBytes(StandardCharsets.UTF_8);
				exchange.sendResponseHeaders(200, response.length);
				try (OutputStream os = exchange.getResponseBody()) {
					os.write(response);
				}
			}
		});
		server.createContext("/test-error", new HttpHandler() {
			@Override
			public void handle(HttpExchange exchange) throws IOException {
				byte[] response = "{\"error\":\"not found\"}".getBytes(StandardCharsets.UTF_8);
				exchange.getResponseHeaders().set("Content-Type", "application/json");
				exchange.sendResponseHeaders(404, response.length);
				try (OutputStream os = exchange.getResponseBody()) {
					os.write(response);
				}
			}
		});
		server.createContext("/test-500-text", new HttpHandler() {
			@Override
			public void handle(HttpExchange exchange) throws IOException {
				byte[] response = "Internal Server Error".getBytes(StandardCharsets.UTF_8);
				exchange.getResponseHeaders().set("Content-Type", "text/plain");
				exchange.sendResponseHeaders(500, response.length);
				try (OutputStream os = exchange.getResponseBody()) {
					os.write(response);
				}
			}
		});
		server.createContext("/test-502-html", new HttpHandler() {
			@Override
			public void handle(HttpExchange exchange) throws IOException {
				byte[] response = "<html><body>502 Bad Gateway</body></html>".getBytes(StandardCharsets.UTF_8);
				exchange.getResponseHeaders().set("Content-Type", "text/html");
				exchange.sendResponseHeaders(502, response.length);
				try (OutputStream os = exchange.getResponseBody()) {
					os.write(response);
				}
			}
		});
		server.createContext("/test-empty-error", new HttpHandler() {
			@Override
			public void handle(HttpExchange exchange) throws IOException {
				exchange.sendResponseHeaders(400, -1);
			}
		});
		server.createContext("/test-query", new HttpHandler() {
			@Override
			public void handle(HttpExchange exchange) throws IOException {
				String query = exchange.getRequestURI().getQuery();
				byte[] response = (query != null ? query : "").getBytes(StandardCharsets.UTF_8);
				exchange.getResponseHeaders().set("Content-Type", "text/plain");
				exchange.sendResponseHeaders(200, response.length);
				try (OutputStream os = exchange.getResponseBody()) {
					os.write(response);
				}
			}
		});
		server.createContext("/test-retry-transient", new HttpHandler() {
			@Override
			public void handle(HttpExchange exchange) throws IOException {
				int count = retryTransientCalls.incrementAndGet();
				if (count == 1) {
					byte[] response = "Internal Server Error".getBytes(StandardCharsets.UTF_8);
					exchange.getResponseHeaders().set("Content-Type", "text/plain");
					exchange.sendResponseHeaders(500, response.length);
					try (OutputStream os = exchange.getResponseBody()) {
						os.write(response);
					}
				} else {
					byte[] response = "recovered".getBytes(StandardCharsets.UTF_8);
					exchange.getResponseHeaders().set("Content-Type", "text/plain");
					exchange.sendResponseHeaders(200, response.length);
					try (OutputStream os = exchange.getResponseBody()) {
						os.write(response);
					}
				}
			}
		});
		server.createContext("/test-retry-503", new HttpHandler() {
			@Override
			public void handle(HttpExchange exchange) throws IOException {
				retry503Calls.incrementAndGet();
				byte[] response = "Service Unavailable".getBytes(StandardCharsets.UTF_8);
				exchange.getResponseHeaders().set("Content-Type", "text/plain");
				exchange.sendResponseHeaders(503, response.length);
				try (OutputStream os = exchange.getResponseBody()) {
					os.write(response);
				}
			}
		});
		server.createContext("/test-retry-404", new HttpHandler() {
			@Override
			public void handle(HttpExchange exchange) throws IOException {
				retry404Calls.incrementAndGet();
				byte[] response = "Not Found".getBytes(StandardCharsets.UTF_8);
				exchange.getResponseHeaders().set("Content-Type", "text/plain");
				exchange.sendResponseHeaders(404, response.length);
				try (OutputStream os = exchange.getResponseBody()) {
					os.write(response);
				}
			}
		});
		server.createContext("/test-post-500", new HttpHandler() {
			@Override
			public void handle(HttpExchange exchange) throws IOException {
				post500Calls.incrementAndGet();
				byte[] response = "Post Error".getBytes(StandardCharsets.UTF_8);
				exchange.getResponseHeaders().set("Content-Type", "text/plain");
				exchange.sendResponseHeaders(500, response.length);
				try (OutputStream os = exchange.getResponseBody()) {
					os.write(response);
				}
			}
		});
		server.createContext("/test-post-retry", new HttpHandler() {
			@Override
			public void handle(HttpExchange exchange) throws IOException {
				int count = postRetryCalls.incrementAndGet();
				if (count == 1) {
					byte[] response = "Post Fail".getBytes(StandardCharsets.UTF_8);
					exchange.getResponseHeaders().set("Content-Type", "text/plain");
					exchange.sendResponseHeaders(500, response.length);
					try (OutputStream os = exchange.getResponseBody()) {
						os.write(response);
					}
				} else {
					byte[] response = "post recovered".getBytes(StandardCharsets.UTF_8);
					exchange.getResponseHeaders().set("Content-Type", "text/plain");
					exchange.sendResponseHeaders(200, response.length);
					try (OutputStream os = exchange.getResponseBody()) {
						os.write(response);
					}
				}
			}
		});
		server.createContext("/test-no-retry-500", new HttpHandler() {
			@Override
			public void handle(HttpExchange exchange) throws IOException {
				noRetryCalls.incrementAndGet();
				byte[] response = "No Retry Error".getBytes(StandardCharsets.UTF_8);
				exchange.getResponseHeaders().set("Content-Type", "text/plain");
				exchange.sendResponseHeaders(500, response.length);
				try (OutputStream os = exchange.getResponseBody()) {
					os.write(response);
				}
			}
		});
		server.createContext("/test-user-agent", new HttpHandler() {
			@Override
			public void handle(HttpExchange exchange) throws IOException {
				String ua = exchange.getRequestHeaders().getFirst("User-Agent");
				byte[] response = (ua != null ? ua : "").getBytes(StandardCharsets.UTF_8);
				exchange.getResponseHeaders().set("Content-Type", "text/plain");
				exchange.sendResponseHeaders(200, response.length);
				try (OutputStream os = exchange.getResponseBody()) {
					os.write(response);
				}
			}
		});
		server.setExecutor(null);
		server.start();
		serverPort = server.getAddress().getPort();
	}

	@AfterAll
	static void stopServer() {
		if (server != null) {
			server.stop(0);
		}
	}

	@Test
	void testUrlResolution() {
		assertEquals("https://api.com/v1/users", Request.RequestBuilder.resolveUrl("https://api.com/v1", "users"));
		assertEquals("https://api.com/v1/users", Request.RequestBuilder.resolveUrl("https://api.com/v1/", "/users"));
		assertEquals("https://api.com/v1/users", Request.RequestBuilder.resolveUrl("https://api.com/v1/", "users"));
		assertEquals("https://api.com/v1/users", Request.RequestBuilder.resolveUrl("https://api.com/v1", "/users"));
		assertEquals("https://api.com/v1?page=1", Request.RequestBuilder.resolveUrl("https://api.com/v1", "?page=1"));
		assertEquals(
				"https://other.com/data",
				Request.RequestBuilder.resolveUrl("https://api.com/v1", "https://other.com/data"));
		assertEquals("users", Request.RequestBuilder.resolveUrl(null, "users"));
	}

	@Test
	void testGetRequest() throws Exception {
		Request client = Request.builder()
				.baseUrl("http://127.0.0.1:" + serverPort)
				.timeout(Duration.ofSeconds(5))
				.build();

		Request.Response<String> res = client.get("/test-get").sendAsync().get();
		assertEquals(200, res.statusCode());
		assertEquals("hello world", res.body());
		assertEquals("test-val", res.header("X-Custom-Header"));
	}

	@Test
	void testGetByteArray() throws Exception {
		Request client =
				Request.builder().baseUrl("http://127.0.0.1:" + serverPort).build();

		Request.Response<byte[]> res = client.get("/test-get")
				.sendAsync(Request.BodyHandlers.ofByteArray())
				.get();
		assertEquals(200, res.statusCode());
		assertArrayEquals("hello world".getBytes(StandardCharsets.UTF_8), res.body());
	}

	@Test
	void testGetLines() throws Exception {
		Request client =
				Request.builder().baseUrl("http://127.0.0.1:" + serverPort).build();

		Request.Response<Stream<String>> res = client.get("/test-lines")
				.sendAsync(Request.BodyHandlers.ofLines())
				.get();
		assertEquals(200, res.statusCode());
		assertEquals("line1,line2,line3", res.body().collect(Collectors.joining(",")));
	}

	@Test
	void testPostJsonWithAuth() throws Exception {
		AtomicInteger refreshCalls = new AtomicInteger();
		AuthProvider authProvider = new AuthProvider() {
			@Override
			public CompletableFuture<Void> refreshIfNeeded() {
				refreshCalls.incrementAndGet();
				return CompletableFuture.completedFuture(null);
			}

			@Override
			public String getAccessToken() {
				return "secret-token";
			}
		};

		Request client = Request.builder()
				.baseUrl("http://127.0.0.1:" + serverPort)
				.authProvider(authProvider)
				.build();

		Request.Response<String> res =
				client.post("/test-post").json("{\"foo\":\"bar\"}").sendAsync().get();

		assertEquals(200, res.statusCode());
		assertEquals("echo:{\"foo\":\"bar\"}|auth:Bearer secret-token", res.body());
		assertEquals(1, refreshCalls.get());
	}

	@Test
	void testPostWithoutAuth() throws Exception {
		AuthProvider authProvider = new AuthProvider() {
			@Override
			public CompletableFuture<Void> refreshIfNeeded() {
				return CompletableFuture.completedFuture(null);
			}

			@Override
			public String getAccessToken() {
				return "secret-token";
			}
		};

		Request client = Request.builder()
				.baseUrl("http://127.0.0.1:" + serverPort)
				.authProvider(authProvider)
				.build();

		Request.Response<String> res = client.post("/test-post")
				.withoutAuth()
				.body("raw-data")
				.sendAsync()
				.get();

		assertEquals(200, res.statusCode());
		assertEquals("echo:raw-data|auth:null", res.body());
	}

	@Test
	void testErrorResponse() throws Exception {
		Request client =
				Request.builder().baseUrl("http://127.0.0.1:" + serverPort).build();

		ExecutionException ex =
				assertThrows(ExecutionException.class, () -> client.get("/test-error").sendAsync().get());
		assertTrue(ex.getCause() instanceof HttpException);
		HttpException httpEx = (HttpException) ex.getCause();
		assertEquals(404, httpEx.statusCode());
		assertNotNull(httpEx.errorBody());
		assertEquals("not found", httpEx.errorBody().get("error").asText());
		assertEquals("{\"error\":\"not found\"}", httpEx.rawBody());
	}

	@Test
	void testErrorResponseTextFallback() throws Exception {
		Request client =
				Request.builder().baseUrl("http://127.0.0.1:" + serverPort).build();

		ExecutionException ex =
				assertThrows(ExecutionException.class, () -> client.get("/test-500-text").sendAsync().get());
		assertTrue(ex.getCause() instanceof HttpException);
		HttpException httpEx = (HttpException) ex.getCause();
		assertEquals(500, httpEx.statusCode());
		assertNotNull(httpEx.errorBody());
		assertTrue(httpEx.errorBody().isTextual());
		assertEquals("Internal Server Error", httpEx.errorBody().asText());
		assertEquals("Internal Server Error", httpEx.rawBody());
	}

	@Test
	void testErrorResponseHtmlFallback() throws Exception {
		Request client =
				Request.builder().baseUrl("http://127.0.0.1:" + serverPort).build();

		ExecutionException ex =
				assertThrows(ExecutionException.class, () -> client.get("/test-502-html").sendAsync().get());
		assertTrue(ex.getCause() instanceof HttpException);
		HttpException httpEx = (HttpException) ex.getCause();
		assertEquals(502, httpEx.statusCode());
		assertNotNull(httpEx.errorBody());
		assertTrue(httpEx.errorBody().isTextual());
		assertEquals("<html><body>502 Bad Gateway</body></html>", httpEx.errorBody().asText());
		assertEquals("<html><body>502 Bad Gateway</body></html>", httpEx.rawBody());
	}

	@Test
	void testEmptyErrorResponse() throws Exception {
		Request client =
				Request.builder().baseUrl("http://127.0.0.1:" + serverPort).build();

		ExecutionException ex =
				assertThrows(ExecutionException.class, () -> client.get("/test-empty-error").sendAsync().get());
		assertTrue(ex.getCause() instanceof HttpException);
		HttpException httpEx = (HttpException) ex.getCause();
		assertEquals(400, httpEx.statusCode());
		assertNull(httpEx.errorBody());
		assertTrue(httpEx.rawBody() == null || httpEx.rawBody().isEmpty());
	}

	@Test
	void testMultipartBodyBuilder() {
		byte[] body = Request.buildMultipartBody(
				"test-boundary", "file-content".getBytes(StandardCharsets.UTF_8), "file.txt", "abc123hash");
		String text = new String(body, StandardCharsets.UTF_8);
		assertTrue(text.contains("--test-boundary"));
		assertTrue(text.contains("name=\"hash\""));
		assertTrue(text.contains("abc123hash"));
		assertTrue(text.contains("name=\"file\"; filename=\"file.txt\""));
		assertTrue(text.contains("file-content"));
	}

	@Test
	void testSingleQueryStringParam() throws Exception {
		Request client =
				Request.builder().baseUrl("http://127.0.0.1:" + serverPort).build();

		Request.Response<String> res = client.get("/test-query").query("page", 1).sendAsync().get();
		assertEquals(200, res.statusCode());
		assertEquals("page=1", res.body());
	}

	@Test
	void testMultipleQueryParams() throws Exception {
		Request client =
				Request.builder().baseUrl("http://127.0.0.1:" + serverPort).build();

		Request.Response<String> res = client.get("/test-query")
				.query("page", 1)
				.query("size", 20)
				.sendAsync()
				.get();
		assertEquals(200, res.statusCode());
		assertEquals("page=1&size=20", res.body());
	}

	@Test
	void testRepeatedQueryKey() throws Exception {
		Request client =
				Request.builder().baseUrl("http://127.0.0.1:" + serverPort).build();

		Request.Response<String> res = client.get("/test-query")
				.query("tags", "a")
				.query("tags", "b")
				.sendAsync()
				.get();
		assertEquals(200, res.statusCode());
		assertEquals("tags=a&tags=b", res.body());
	}

	@Test
	void testListQueryParam() throws Exception {
		Request client =
				Request.builder().baseUrl("http://127.0.0.1:" + serverPort).build();

		Request.Response<String> res = client.get("/test-query")
				.query("tags", Arrays.asList("a", "b"))
				.sendAsync()
				.get();
		assertEquals(200, res.statusCode());
		assertEquals("tags=a&tags=b", res.body());
	}

	@Test
	void testMapQueryReplaces() throws Exception {
		Request client =
				Request.builder().baseUrl("http://127.0.0.1:" + serverPort).build();

		Request.Response<String> res = client.get("/test-query")
				.query("tags", "a")
				.query(Collections.singletonMap("tags", "b"))
				.sendAsync()
				.get();
		assertEquals(200, res.statusCode());
		assertEquals("tags=b", res.body());
	}

	@Test
	void testNullQueryKeySkipped() throws Exception {
		Request client =
				Request.builder().baseUrl("http://127.0.0.1:" + serverPort).build();

		Request.Response<String> res = client.get("/test-query")
				.query(null, "value")
				.sendAsync()
				.get();
		assertEquals(200, res.statusCode());
		assertEquals("", res.body());
	}

	@Test
	void testNullStringValueSkipped() throws Exception {
		Request client =
				Request.builder().baseUrl("http://127.0.0.1:" + serverPort).build();

		Request.Response<String> res = client.get("/test-query")
				.query("sort", (String) null)
				.sendAsync()
				.get();
		assertEquals(200, res.statusCode());
		assertEquals("", res.body());
	}

	@Test
	void testEmptyStringValueSkipped() throws Exception {
		Request client =
				Request.builder().baseUrl("http://127.0.0.1:" + serverPort).build();

		Request.Response<String> res = client.get("/test-query")
				.query("sort", "")
				.sendAsync()
				.get();
		assertEquals(200, res.statusCode());
		assertEquals("", res.body());
	}

	@Test
	void testQueryUrlEncoding() throws Exception {
		Request client =
				Request.builder().baseUrl("http://127.0.0.1:" + serverPort).build();

		Request.Response<String> res = client.get("/test-query")
				.query("query", "hello world")
				.sendAsync()
				.get();
		assertEquals(200, res.statusCode());
		assertTrue(res.body().contains("query=hello+world") || res.body().contains("query=hello%20world"));
	}

	@Test
	void testQueryAppendedToExistingQueryString() throws Exception {
		Request client =
				Request.builder().baseUrl("http://127.0.0.1:" + serverPort).build();

		Request.Response<String> res = client.get("/test-query?page=0")
				.query("sort", "newest")
				.sendAsync()
				.get();
		assertEquals(200, res.statusCode());
		assertEquals("page=0&sort=newest", res.body());
	}

	@Test
	void testBuildMultipartFormData() {
		String boundary = "testboundary123";
		byte[] fileContent = "dummy png data".getBytes(StandardCharsets.UTF_8);
		byte[] body = Request.buildMultipartFormData(boundary, "image", "sample.png", "image/png", fileContent);

		String bodyString = new String(body, StandardCharsets.UTF_8);
		assertTrue(bodyString.contains("--" + boundary));
		assertTrue(bodyString.contains("name=\"image\"; filename=\"sample.png\""));
		assertTrue(bodyString.contains("Content-Type: image/png"));
		assertTrue(bodyString.contains("dummy png data"));
		assertTrue(bodyString.endsWith("--" + boundary + "--\r\n"));
	}
	@Test
	void testRetrySuccessAfterTransient500() throws Exception {
		retryTransientCalls.set(0);
		Request client = Request.builder()
				.baseUrl("http://127.0.0.1:" + serverPort)
				.retryStrategy(new DefaultRetryStrategy(3, Duration.ofMillis(20), 2.0, false))
				.build();

		Request.Response<String> res = client.get("/test-retry-transient").sendAsync().get();
		assertEquals(200, res.statusCode());
		assertEquals("recovered", res.body());
		assertEquals(2, retryTransientCalls.get());
	}

	@Test
	void testRetryExhaustionOnPersistent503() {
		retry503Calls.set(0);
		Request client = Request.builder()
				.baseUrl("http://127.0.0.1:" + serverPort)
				.retryStrategy(new DefaultRetryStrategy(3, Duration.ofMillis(10), 2.0, false))
				.build();

		ExecutionException ex =
				assertThrows(ExecutionException.class, () -> client.get("/test-retry-503").sendAsync().get());
		assertTrue(ex.getCause() instanceof HttpException);
		HttpException httpEx = (HttpException) ex.getCause();
		assertEquals(503, httpEx.statusCode());
		assertEquals(4, retry503Calls.get());
	}

	@Test
	void testNoRetryOn404ClientError() {
		retry404Calls.set(0);
		Request client = Request.builder()
				.baseUrl("http://127.0.0.1:" + serverPort)
				.retryStrategy(new DefaultRetryStrategy(3, Duration.ofMillis(10), 2.0, false))
				.build();

		ExecutionException ex =
				assertThrows(ExecutionException.class, () -> client.get("/test-retry-404").sendAsync().get());
		assertTrue(ex.getCause() instanceof HttpException);
		HttpException httpEx = (HttpException) ex.getCause();
		assertEquals(404, httpEx.statusCode());
		assertEquals(1, retry404Calls.get());
	}

	@Test
	void testNoRetryOnNetworkException() {
		Request client = Request.builder()
				.baseUrl("http://127.0.0.1:1")
				.timeout(Duration.ofMillis(500))
				.retryStrategy(new DefaultRetryStrategy(3, Duration.ofMillis(10), 2.0, false))
				.build();

		ExecutionException ex =
				assertThrows(ExecutionException.class, () -> client.get("/unreachable").sendAsync().get());
		assertTrue(ex.getCause() instanceof IOException);
	}

	@Test
	void testPostDoesNotRetryByDefault() {
		post500Calls.set(0);
		Request client = Request.builder()
				.baseUrl("http://127.0.0.1:" + serverPort)
				.retryStrategy(new DefaultRetryStrategy(3, Duration.ofMillis(10), 2.0, false))
				.build();

		ExecutionException ex =
				assertThrows(ExecutionException.class, () -> client.post("/test-post-500").sendAsync().get());
		assertTrue(ex.getCause() instanceof HttpException);
		HttpException httpEx = (HttpException) ex.getCause();
		assertEquals(500, httpEx.statusCode());
		assertEquals(1, post500Calls.get());
	}

	@Test
	void testPostWithRetryEnabled() throws Exception {
		postRetryCalls.set(0);
		Request client = Request.builder()
				.baseUrl("http://127.0.0.1:" + serverPort)
				.retryStrategy(new DefaultRetryStrategy(3, Duration.ofMillis(20), 2.0, false))
				.build();

		Request.Response<String> res = client.post("/test-post-retry")
				.retry(true)
				.sendAsync()
				.get();
		assertEquals(200, res.statusCode());
		assertEquals("post recovered", res.body());
		assertEquals(2, postRetryCalls.get());
	}

	@Test
	void testNoRetryOverride() {
		noRetryCalls.set(0);
		Request client = Request.builder()
				.baseUrl("http://127.0.0.1:" + serverPort)
				.retryStrategy(new DefaultRetryStrategy(3, Duration.ofMillis(10), 2.0, false))
				.build();

		ExecutionException ex =
				assertThrows(ExecutionException.class, () -> client.get("/test-no-retry-500").noRetry().sendAsync().get());
		assertTrue(ex.getCause() instanceof HttpException);
		assertEquals(1, noRetryCalls.get());
	}

	@Test
	void testCustomRetryStrategy() throws Exception {
		AtomicInteger customCalls = new AtomicInteger();
		Request client = Request.builder()
				.baseUrl("http://127.0.0.1:" + serverPort)
				.build();

		RetryStrategy custom = (attempt, method, failure) -> {
			customCalls.incrementAndGet();
			return attempt <= 2 ? Duration.ofMillis(5) : null;
		};

		ExecutionException ex = assertThrows(
				ExecutionException.class,
				() -> client.get("/test-no-retry-500").retryStrategy(custom).sendAsync().get());
		assertTrue(ex.getCause() instanceof HttpException);
		assertEquals(3, customCalls.get());
	}

	@Test
	void testDefaultRetryStrategyCalculations() {
		DefaultRetryStrategy strategy = new DefaultRetryStrategy(3, Duration.ofMillis(200), 2.0, false);
		HttpException serverErr = new HttpException("http://test", 500, null, null, null);
		HttpException clientErr = new HttpException("http://test", 400, null, null, null);

		assertEquals(Duration.ofMillis(200), strategy.nextRetryDelay(1, "GET", serverErr));
		assertEquals(Duration.ofMillis(400), strategy.nextRetryDelay(2, "GET", serverErr));
		assertEquals(Duration.ofMillis(800), strategy.nextRetryDelay(3, "GET", serverErr));
		assertNull(strategy.nextRetryDelay(4, "GET", serverErr));
		assertNull(strategy.nextRetryDelay(0, "GET", serverErr));

		assertNull(strategy.nextRetryDelay(1, "GET", clientErr));
		assertNull(strategy.nextRetryDelay(1, "GET", new IOException("connection error")));

		assertEquals(Duration.ofMillis(200), strategy.nextRetryDelay(1, "PUT", serverErr));
		assertEquals(Duration.ofMillis(200), strategy.nextRetryDelay(1, "DELETE", serverErr));
		assertEquals(Duration.ofMillis(200), strategy.nextRetryDelay(1, "HEAD", serverErr));
		assertNull(strategy.nextRetryDelay(1, "POST", serverErr));

		DefaultRetryStrategy postStrategy = strategy.withRetryPost(true);
		assertTrue(postStrategy.retryPost());
		assertEquals(Duration.ofMillis(200), postStrategy.nextRetryDelay(1, "POST", serverErr));
	}

	@Test
	void testDefaultUserAgentAndOverride() throws Exception {
		Request client = Request.builder()
				.baseUrl("http://127.0.0.1:" + serverPort)
				.build();

		Request.Response<String> defaultRes = client.get("/test-user-agent").sendAsync().get();
		assertEquals(200, defaultRes.statusCode());
		assertEquals(Request.DEFAULT_USER_AGENT, defaultRes.body());

		Request.Response<String> overrideRes = client.get("/test-user-agent")
				.header("user-agent", "CustomAgent/1.0")
				.sendAsync()
				.get();
		assertEquals(200, overrideRes.statusCode());
		assertEquals("CustomAgent/1.0", overrideRes.body());
	}
}
