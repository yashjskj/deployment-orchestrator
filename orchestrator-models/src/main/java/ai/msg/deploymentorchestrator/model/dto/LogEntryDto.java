package ai.msg.deploymentorchestrator.model.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;


/** One line in the execution log pane. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LogEntryDto {

    private Long id;

    /** INFO | RUNNING | SUCCESS | WARN | ERROR — drives the colour in the log pane. */
    private String level;

    private String message;

    /** Set when the line belongs to a specific node, so the UI can filter by node. */
    private String nodeId;

    private Instant createdAt;
}
