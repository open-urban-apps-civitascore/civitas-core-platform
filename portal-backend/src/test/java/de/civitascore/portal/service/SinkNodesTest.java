package de.civitascore.portal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import de.civitascore.portal.model.entity.DataSink;
import de.civitascore.portal.model.entity.Pipeline;
import de.civitascore.portal.modelregistry.ModelRegistryGateway;
import de.civitascore.portal.service.SinkNodes.SinkNode;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class SinkNodesTest {

  private static final String SINK_URN =
      "urn:core:platform:civitas:datasink:common:00000000-0000-4000-8000-000000000013";

  @Mock private ModelRegistryGateway modelRegistryGateway;

  @InjectMocks private SinkNodes sinkNodes;

  private static DataSink sink(String logicalUrn) {
    DataSink sink = new DataSink();
    sink.setConfigurationLogicalUrn(logicalUrn);
    return sink;
  }

  private static SinkNode node(String sinkRef) {
    return new SinkNode("n1", sinkRef, null, null, null, null);
  }

  @Nested
  @DisplayName("of(model)")
  class OfModel {

    @Test
    @DisplayName("Reads every field of a sink node and skips nodes of other kinds")
    void readsSinkNodesOnly() {
      Map<String, Object> model =
          Map.of(
              "nodes",
              List.of(
                  Map.of("id", "src", "kind", "source"),
                  Map.of(
                      "id",
                      "s1",
                      "kind",
                      "sink",
                      "sinkRef",
                      SINK_URN + ":latest",
                      "tableId",
                      "7c9e6679-7425-40de-944b-e07fc1f90ae7",
                      "port",
                      "datastream",
                      "element",
                      "urn:e:1.0.0",
                      "entityTypeId",
                      "3d1f0b8e-2c4a-4e6f-9b7d-5a8c1e2f4b60"),
                  Map.of("id", "m", "kind", "mapping")));

      assertThat(SinkNodes.of(model))
          .containsExactly(
              new SinkNode(
                  "s1",
                  SINK_URN + ":latest",
                  "7c9e6679-7425-40de-944b-e07fc1f90ae7",
                  "datastream",
                  "urn:e:1.0.0",
                  "3d1f0b8e-2c4a-4e6f-9b7d-5a8c1e2f4b60"));
    }

    @Test
    @DisplayName("Leaves absent and non-text fields null")
    void absentAndNonTextFieldsAreNull() {
      Map<String, Object> node = new HashMap<>();
      node.put("id", "s1");
      node.put("kind", "sink");
      node.put("sinkRef", SINK_URN + ":latest");
      node.put("tableId", 42);

      assertThat(SinkNodes.of(Map.of("nodes", List.of(node))))
          .containsExactly(new SinkNode("s1", SINK_URN + ":latest", null, null, null, null));
    }

    @Test
    @DisplayName("Gives no nodes for a null model, a model without nodes, or non-map entries")
    void emptyForMissingNodes() {
      assertThat(SinkNodes.of((Map<String, Object>) null)).isEmpty();
      assertThat(SinkNodes.of(Map.of())).isEmpty();
      assertThat(SinkNodes.of(Map.of("nodes", "not a list"))).isEmpty();
      assertThat(SinkNodes.of(Map.of("nodes", List.of("sink", 1)))).isEmpty();
    }
  }

  @Nested
  @DisplayName("of(pipeline)")
  class OfPipeline {

    @Test
    @DisplayName("Reads the sink nodes of the Pipeline's stored graph")
    void readsStoredGraph() {
      Pipeline pipeline = new Pipeline();
      pipeline.setModelUrn("urn:pipeline:1.0.0");
      Map<String, Object> model =
          Map.of("nodes", List.of(Map.of("id", "s1", "kind", "sink", "sinkRef", SINK_URN)));
      when(modelRegistryGateway.fetchPayload("urn:pipeline:1.0.0"))
          .thenReturn(Optional.of(new ModelRegistryGateway.RegistryDocument(model, null)));

      assertThat(sinkNodes.of(pipeline)).extracting(SinkNode::id).containsExactly("s1");
    }

    @Test
    @DisplayName("Gives no nodes for a Pipeline without a stored graph")
    void emptyWithoutGraph() {
      assertThat(sinkNodes.of(new Pipeline())).isEmpty();
      verifyNoInteractions(modelRegistryGateway);
    }
  }

  @Nested
  @DisplayName("SinkNode.refersTo()")
  class RefersTo {

    @Test
    @DisplayName("Matches the storage's logical URN with ':latest' and with a pinned version")
    void matchesLatestAndPinned() {
      DataSink sink = sink(SINK_URN);

      assertThat(node(SINK_URN + ":latest").refersTo(sink)).isTrue();
      assertThat(node(SINK_URN + ":1.0.0").refersTo(sink)).isTrue();
    }

    @Test
    @DisplayName("Does not match another storage's URN")
    void doesNotMatchOtherUrn() {
      DataSink other = sink(SINK_URN.replace("013", "014"));

      assertThat(node(SINK_URN + ":latest").refersTo(other)).isFalse();
    }

    @Test
    @DisplayName("Does not match a URN that only starts with the logical URN")
    void doesNotMatchPrefixWithoutSeparator() {
      DataSink sink = sink(SINK_URN);

      assertThat(node(SINK_URN + "9:latest").refersTo(sink)).isFalse();
      assertThat(node(SINK_URN).refersTo(sink)).isFalse();
    }

    @Test
    @DisplayName("Does not match without a sinkRef or a storage URN")
    void doesNotMatchNulls() {
      assertThat(node(null).refersTo(sink(SINK_URN))).isFalse();
      assertThat(node(SINK_URN + ":latest").refersTo(sink(null))).isFalse();
    }
  }
}
