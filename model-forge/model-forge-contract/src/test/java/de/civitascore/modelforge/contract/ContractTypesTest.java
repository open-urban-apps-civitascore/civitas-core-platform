package de.civitascore.modelforge.contract;

import tools.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ContractTypesTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void artifactIdRejectsBlankValues() {
        assertThatThrownBy(() -> new ArtifactId(" "))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("ArtifactId must not be blank");
    }

    @Test
    void validationResultDerivesValidityFromDiagnostics() {
        var warning = new Diagnostic(DiagnosticSeverity.WARNING, "warning", "warn", "/name");
        var error = new Diagnostic(DiagnosticSeverity.ERROR, "error", "err", "/id");

        assertThat(ValidationResult.of(List.of(warning)).valid()).isTrue();
        assertThat(ValidationResult.of(List.of(warning, error)).valid()).isFalse();
    }

    @Test
    void resultCollectionsAreImmutable() {
        var artifactId = new ArtifactId("urn:example:artifact");
        var result = new ImportResult(artifactId, List.of(artifactId), Map.of());

        assertThatExceptionOfType(UnsupportedOperationException.class)
            .isThrownBy(() -> result.importedArtifactIds().add(artifactId));
    }

    @Test
    void commandsAllowJsonNodeAsExplicitContractType() throws Exception {
        var schema = objectMapper.readTree("{\"type\":\"object\"}");
        var instance = objectMapper.readTree("{\"name\":\"demo\"}");

        var importCommand = new ImportSchemaCommand(schema);
        var validateCommand = new ValidateInstanceCommand(schema, instance);

        assertThat(importCommand.schema()).isSameAs(schema);
        assertThat(validateCommand.instance()).isSameAs(instance);
    }

    @Test
    void copyVersionCommandRequiresAnIdentity() {
        assertThatExceptionOfType(NullPointerException.class)
            .isThrownBy(() -> new CopyVersionCommand(null));
    }

    @Test
    void aCopyIsAMajorOrAMinorCountedFromAnExactVersion() {
        ArtifactId id = new ArtifactId("urn:core:platform:civitas:datastructure:common:6ddf8001-3ba6-83db-8d23-b547419c1ff2");
        assertThatThrownBy(() -> new CopyVersionCommand(id, VersionBump.PATCH, null))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CopyVersionCommand(id, VersionBump.MINOR, "latest"))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aCopyIntoADataStructureNamesAnExactVersionAndATitle() {
        String logical = "urn:core:platform:civitas:datastructure:common:6ddf8001-3ba6-83db-8d23-b547419c1ff2";
        UUID target = UUID.randomUUID();
        assertThatExceptionOfType(NullPointerException.class)
            .isThrownBy(() -> new CopyIntoDataStructureCommand(null, target, "Copy"));
        assertThatThrownBy(() -> new CopyIntoDataStructureCommand(new ArtifactId(logical), target, "Copy"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CopyIntoDataStructureCommand(new ArtifactId(logical + ":latest"), target, "Copy"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CopyIntoDataStructureCommand(new ArtifactId(logical + ":1.0.0"), target, " "))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void importSchemaCommandDefaultsItsChangeClass() throws Exception {
        var schema = objectMapper.readTree("{\"type\":\"object\"}");

        assertThat(new ImportSchemaCommand(schema, null, null, false).bump()).isEqualTo(VersionBump.PATCH);
        assertThat(new ImportSchemaCommand(schema).preserveVersion()).isFalse();
    }

    @Test
    void anOverwriteNamesTheExactVersionItReplaces() {
        var content = objectMapper.createObjectNode();
        String logical = "urn:core:platform:civitas:datasink:common:2630fd2b-e868-4955-88b7-fa356639b110";

        for (String urn : List.of(logical, logical + ":latest")) {
            assertThatThrownBy(() -> new OverwriteVersionCommand(
                new ArtifactId(urn), ArtifactKind.DATA_SINK, content, null))
                .isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(new OverwriteVersionCommand(
            new ArtifactId(logical + ":1.0.0"), ArtifactKind.DATA_SINK, content, null).artifactId().version())
            .isEqualTo("1.0.0");
    }

    @Test
    void anImportOverwriteClaimsNoVersionAndCountsFromNone() throws Exception {
        var schema = objectMapper.readTree("{\"$defs\":{}}");

        assertThatThrownBy(() -> new ImportSchemaCommand(schema, VersionBump.MINOR, "1.0.0", true, null, null, "1.0.0"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ImportSchemaCommand(schema, VersionBump.MINOR, null, false, "1.0.0", null, "1.0.0"))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void anImportOverwriteNamesTheExactVersionItReplaces() throws Exception {
        var schema = objectMapper.readTree("{\"$defs\":{}}");

        assertThatThrownBy(() -> new ImportSchemaCommand(schema, VersionBump.MINOR, null, false, null, null, "latest"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThat(new ImportSchemaCommand(schema, VersionBump.MINOR, null, false, null, null, "2.0.0")
            .overwriteVersion()).isEqualTo("2.0.0");
    }
}
