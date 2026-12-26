package com.netflix.MovieAPI.mcp;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.modelcontextprotocol.json.jackson2.JacksonMcpJsonMapper;

import com.netflix.MovieAPI.exceptions.MovieNotFoundException;
import com.netflix.MovieAPI.service.MovieService;

import jakarta.annotation.PreDestroy;

import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpSyncServer;
import io.modelcontextprotocol.server.McpServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.server.transport.StdioServerTransportProvider;
import io.modelcontextprotocol.spec.McpSchema;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.function.Supplier;

@Component
@Profile("mcp")
public class MovieMcpServerRunner implements ApplicationRunner {

    private static final Logger log =
            LoggerFactory.getLogger(MovieMcpServerRunner.class);

    private static final int MAX_PAGE_SIZE = 50;

    private final MovieService movieService;
    private final ObjectMapper objectMapper;

    private McpSyncServer mcpServer;

    public MovieMcpServerRunner(
            MovieService movieService,
            ObjectMapper objectMapper) {

        this.movieService = movieService;
        this.objectMapper = objectMapper;
    }

    @Override
    public void run(ApplicationArguments args)
            throws InterruptedException {

        var jsonMapper = new JacksonMcpJsonMapper(objectMapper);

        var transport =
                new StdioServerTransportProvider(jsonMapper);

        mcpServer = McpServer.sync(transport)
                .serverInfo("movie-api-mcp", "1.0.0")
                .capabilities(
                        McpSchema.ServerCapabilities.builder()
                                .tools(true)
                                .build()
                )
                .build();

        mcpServer.addTool(getAllMoviesTool());
        mcpServer.addTool(getMovieByIdTool());
        mcpServer.addTool(searchMoviesByTitleTool());
        mcpServer.addTool(getMoviesPageTool());

        log.info("MovieAPI MCP Server started.");

        // Keep the non-web process alive.
        new CountDownLatch(1).await();
    }

    // 1. Get all movies

    private SyncToolSpecification getAllMoviesTool() {

        return SyncToolSpecification.builder()
                .tool(McpSchema.Tool.builder()
                        .name("get_all_movies")
                        .description(
                                "Returns all movies stored in the MovieAPI database. " +
                                        "Use real database results only; do not invent movies."
                        )
                        .inputSchema(
                                objectSchema(Map.of(), List.of())
                        )
                        .build()
                )
                .callHandler((exchange, request) ->
                        executeTool(movieService::getAllMovies)
                )
                .build();
    }

    // 2. Get movie by ID

    private SyncToolSpecification getMovieByIdTool() {

        return SyncToolSpecification.builder()
                .tool(McpSchema.Tool.builder()
                        .name("get_movie_by_id")
                        .description(
                                "Returns the details of one movie using its numeric movie ID."
                        )
                        .inputSchema(
                                objectSchema(
                                        Map.of(
                                                "movieId",
                                                Map.of(
                                                        "type", "integer",
                                                        "minimum", 1
                                                )
                                        ),
                                        List.of("movieId")
                                )
                        )
                        .build()
                )
                .callHandler((exchange, request) ->
                        executeTool(() -> {

                            int movieId = requiredInt(
                                    request.arguments(),
                                    "movieId"
                            );

                            if (movieId < 1) {
                                throw new IllegalArgumentException(
                                        "movieId must be greater than zero."
                                );
                            }

                            return movieService.getMovie(movieId);
                        })
                )
                .build();
    }

    // 3. Search movies by title

    private SyncToolSpecification searchMoviesByTitleTool() {

        return SyncToolSpecification.builder()
                .tool(McpSchema.Tool.builder()
                        .name("search_movies_by_title")
                        .description(
                                "Searches movies by a title fragment, case-insensitively."
                        )
                        .inputSchema(
                                objectSchema(
                                        Map.of(
                                                "title",
                                                Map.of(
                                                        "type", "string",
                                                        "minLength", 1,
                                                        "maxLength", 100
                                                )
                                        ),
                                        List.of("title")
                                )
                        )
                        .build()
                )
                .callHandler((exchange, request) ->
                        executeTool(() -> {

                            String title = requiredString(
                                    request.arguments(),
                                    "title"
                            );

                            if (title.isBlank() || title.length() > 100) {
                                throw new IllegalArgumentException(
                                        "title must contain between 1 and 100 characters."
                                );
                            }

                            return movieService.searchMoviesByTitle(
                                    title.trim()
                            );
                        })
                )
                .build();
    }

    // 4. Get paginated movies

    private SyncToolSpecification getMoviesPageTool() {

        return SyncToolSpecification.builder()
                .tool(McpSchema.Tool.builder()
                        .name("get_movies_page")
                        .description(
                                "Returns a page of movies. " +
                                        "pageNumber is zero-based and pageSize must be between 1 and 50."
                        )
                        .inputSchema(
                                objectSchema(
                                        Map.of(
                                                "pageNumber",
                                                Map.of(
                                                        "type", "integer",
                                                        "minimum", 0
                                                ),
                                                "pageSize",
                                                Map.of(
                                                        "type", "integer",
                                                        "minimum", 1,
                                                        "maximum", MAX_PAGE_SIZE
                                                )
                                        ),
                                        List.of("pageNumber", "pageSize")
                                )
                        )
                        .build()
                )
                .callHandler((exchange, request) ->
                        executeTool(() -> {

                            int pageNumber = requiredInt(
                                    request.arguments(),
                                    "pageNumber"
                            );

                            int pageSize = requiredInt(
                                    request.arguments(),
                                    "pageSize"
                            );

                            if (pageNumber < 0) {
                                throw new IllegalArgumentException(
                                        "pageNumber must be zero or greater."
                                );
                            }

                            if (pageSize < 1 ||
                                    pageSize > MAX_PAGE_SIZE) {

                                throw new IllegalArgumentException(
                                        "pageSize must be between 1 and "
                                                + MAX_PAGE_SIZE
                                );
                            }

                            return movieService
                                    .getAllMoviesWithPagination(
                                            pageNumber,
                                            pageSize
                                    );
                        })
                )
                .build();
    }

    // JSON Schema helper

    private McpSchema.JsonSchema objectSchema(
            Map<String, Object> properties,
            List<String> required) {

        return new McpSchema.JsonSchema(
                "object",
                properties,
                required,
                false,
                null,
                null
        );
    }

    // Input validation

    private int requiredInt(
            Map<String, Object> arguments,
            String name) {

        Object value = arguments.get(name);

        if (!(value instanceof Number number)) {
            throw new IllegalArgumentException(
                    name + " must be an integer."
            );
        }

        double doubleValue = number.doubleValue();
        int intValue = number.intValue();

        if (doubleValue != intValue) {
            throw new IllegalArgumentException(
                    name + " must be an integer."
            );
        }

        return intValue;
    }

    private String requiredString(
            Map<String, Object> arguments,
            String name) {

        Object value = arguments.get(name);

        if (!(value instanceof String text)) {
            throw new IllegalArgumentException(
                    name + " must be a string."
            );
        }

        return text;
    }

    // Tool execution and error handling

    private McpSchema.CallToolResult executeTool(
            Supplier<?> action) {

        try {
            return success(action.get());

        } catch (IllegalArgumentException exception) {

            return error(exception.getMessage());

        } catch (MovieNotFoundException exception) {

            return error("Movie not found.");

        } catch (Exception exception) {

            log.error("MCP tool execution failed", exception);

            return error(
                    "Unable to complete the request. " +
                            "Check the MovieAPI server logs."
            );
        }
    }

    // Successful result

    private McpSchema.CallToolResult success(Object data) {

        try {

            String json = objectMapper
                    .writerWithDefaultPrettyPrinter()
                    .writeValueAsString(data);

            return McpSchema.CallToolResult.builder()
                    .content(
                            List.of(new McpSchema.TextContent(json))
                    )
                    .isError(false)
                    .build();

        } catch (JsonProcessingException exception) {

            log.error("Failed to serialize MCP result", exception);

            return error("The server could not serialize the result.");
        }
    }

    // Error result

    private McpSchema.CallToolResult error(String message) {

        return McpSchema.CallToolResult.builder()
                .content(
                        List.of(new McpSchema.TextContent(message))
                )
                .isError(true)
                .build();
    }

    @PreDestroy
    public void shutdown() {

        if (mcpServer != null) {
            mcpServer.close();
            log.info("MovieAPI MCP Server stopped.");
        }
    }
}
