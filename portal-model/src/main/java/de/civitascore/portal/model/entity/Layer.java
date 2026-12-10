package de.civitascore.portal.model.entity;

import de.civitascore.portal.model.entity.base.DataSetOwnedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Represents a WFS/WMS layer derived from a {@link DataSinkTable}, belonging to a {@link DataSet}.
 * Each layer has a name unique in its Dataset and optionally references a default {@link Style} and
 * a set of alternative styles.
 */
@Entity
@Table(name = "layers")
@Getter
@Setter
public class Layer extends DataSetOwnedEntity {

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "data_sink_table_id", nullable = false)
  @NotNull private DataSinkTable table;

  /**
   * The API that publishes this Layer. Null only for a Layer created before Layers were linked to
   * their API in a Dataset that had no API to publish it.
   */
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "named_api_id")
  private NamedApi namedApi;

  @NotBlank @Column(name = "layer_name", nullable = false)
  private String layerName;

  @Column(name = "title")
  private String title;

  @Column(name = "description", columnDefinition = "TEXT")
  private String description;

  @Column(name = "attribute", columnDefinition = "text[]")
  private List<String> attribute;

  @Column(name = "geometry_column_ref")
  private String geometryColumnRef;

  @Column(name = "cql_filter", columnDefinition = "TEXT")
  private String cqlFilter;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "default_style_id")
  private Style defaultStyle;

  @ManyToMany(fetch = FetchType.LAZY)
  @JoinTable(
      name = "layer_alternative_styles",
      joinColumns = @JoinColumn(name = "layer_id"),
      inverseJoinColumns = @JoinColumn(name = "style_id"))
  private Set<Style> alternativeStyles = new HashSet<>();

  @Column(name = "crs")
  private String crs;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "native_bounding_box", columnDefinition = "jsonb")
  private Map<String, Object> nativeBoundingBox;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "lat_lon_bounding_box", columnDefinition = "jsonb")
  private Map<String, Object> latLonBoundingBox;
}
