package com.jean325.threadkeeper.provider.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jean325.threadkeeper.global.error.ApiException;
import com.jean325.threadkeeper.provider.dto.BridgeImportPayload;
import com.jean325.threadkeeper.provider.dto.RunProviderImportRequest;
import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
public class ProcessBridgeImportClient implements BridgeImportClient {

    private final ObjectMapper objectMapper;

    public ProcessBridgeImportClient(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public BridgeImportPayload runImport(RunProviderImportRequest request, String sessionHome) {
        validateSessionRoot(request, sessionHome);
        try {
            Process process = new ProcessBuilder(buildCommand(request, sessionHome))
                    .directory(resolveBridgeDirectory(request).toFile())
                    .redirectErrorStream(true)
                    .start();

            String output = new String(process.getInputStream().readAllBytes());
            int exitCode = process.waitFor();
            if (exitCode != 0) {
                throw new ApiException(
                        "BRIDGE_IMPORT_FAILED",
                        "Bridge process exited with status " + exitCode,
                        HttpStatus.BAD_GATEWAY
                );
            }

            JsonNode root = objectMapper.readTree(output);
            return objectMapper.treeToValue(transformPayload(root), BridgeImportPayload.class);
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            throw new ApiException("BRIDGE_OUTPUT_INVALID", "Bridge did not return valid session JSON.", HttpStatus.BAD_GATEWAY);
        } catch (IOException ex) {
            throw new ApiException("BRIDGE_IO_FAILED",
                    "Could not execute/read the Node.js bridge (" + ex.getClass().getSimpleName()
                            + "). Check node, bridge directory and filesystem permissions.", HttpStatus.BAD_GATEWAY);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new ApiException(
                    "BRIDGE_IMPORT_FAILED",
                    "Bridge import was interrupted.",
                    HttpStatus.BAD_GATEWAY
            );
        }
    }

    private void validateSessionRoot(RunProviderImportRequest request, String sessionHome) {
        String target = request.targetOrDefault();
        if (!"codex".equals(target) && !"claude".equals(target)) return;
        String leaf = "codex".equals(target) ? "sessions" : "projects";
        Path root = sessionHome == null || sessionHome.isBlank()
                ? Path.of(System.getProperty("user.home"), "." + target, leaf) : Path.of(sessionHome);
        if (!Files.isDirectory(root) || !Files.isReadable(root)) {
            throw new ApiException("SESSION_ROOT_NOT_READABLE", "Session root is not a readable directory: " + root,
                    HttpStatus.BAD_REQUEST);
        }
        if (root.getFileName() != null && root.getFileName().toString().equals("." + target)
                && Files.isDirectory(root.resolve(leaf))) {
            throw new ApiException("INVALID_SESSION_ROOT", "Use the " + leaf + " directory: " + root.resolve(leaf),
                    HttpStatus.BAD_REQUEST);
        }
    }

    List<String> buildCommand(RunProviderImportRequest request, String sessionHome) {
        List<String> command = new ArrayList<>();
        command.add("node");
        command.add("src/cli.js");
        if (request.hasMigratorPath()) {
            command.add("--migrator-path");
            command.add(request.migratorPath());
        }
        command.add("--profile");
        command.add(request.profile() == null ? "full" : request.profile());
        command.add("--target");
        command.add(request.targetOrDefault());
        if (request.includeSensitive()) {
            command.add("--include-sensitive");
        }
        if (sessionHome != null && !sessionHome.isBlank()
                && ("codex".equals(request.targetOrDefault()) || "claude".equals(request.targetOrDefault()))) {
            command.add("claude".equals(request.targetOrDefault()) ? "--claude-home" : "--codex-home");
            command.add(sessionHome);
        }
        return command;
    }

    private Path resolveBridgeDirectory(RunProviderImportRequest request) {
        if (request.bridgePath() != null && !request.bridgePath().isBlank()) {
            return Path.of(request.bridgePath());
        }
        return Path.of("").toAbsolutePath().getParent().resolve("agent-state-migrator-bridge");
    }

    JsonNode transformPayload(JsonNode root) {
        if (!root.has("sourceSessions")) {
            return root;
        }

        for (JsonNode session : root.get("sourceSessions")) {
            JsonNode metadata = session.get("metadata");
            if (metadata != null && !metadata.isMissingNode()) {
                ((com.fasterxml.jackson.databind.node.ObjectNode) session)
                        .put("metadataJson", metadata.toString());
            }
        }
        return root;
    }
}
