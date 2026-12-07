package de.civitascore.portal.model.entity;

import de.civitascore.portal.model.embedded.ApiStandard;
import de.civitascore.portal.model.entity.base.NamedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.util.ArrayList;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;

/**
 * A named API endpoint exposed by a {@link DataSet}. Each entry produces one APISIX route at {@code
 * /v1/datasets/{datasetId}/{slug}} after release.
 *
 * <p>{@code slug} and {@code standard} are immutable once the dataset reaches AVAILABLE. Slug
 * format ({@code ^[a-z0-9]([a-z0-9-]*[a-z0-9])?$}, max 32 chars) is enforced at the DTO boundary;
 * uniqueness within a dataset is enforced by the DB via {@code uk_named_api_dataset_slug}.
 */
@Entity
@Table(
    name = "named_apis",
    uniqueConstraints =
        @UniqueConstraint(
            name = "uk_named_api_dataset_slug",
            columnNames = {"dataset_id", "slug"}),
    indexes = {@Index(name = "idx_named_api_dataset", columnList = "dataset_id")})
@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
public class NamedApi extends NamedEntity {

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "dataset_id", nullable = false)
  private DataSet dataSet;

  @Column(name = "slug", nullable = false, length = 32)
  private String slug;

  @Enumerated(EnumType.STRING)
  @Column(name = "standard", nullable = false, length = 16)
  private ApiStandard standard;

  @Column(name = "version", length = 32)
  private String version;

  /**
   * "Enable subscriptions" (AC-55, AC-56). Only an NGSI_LD API can have it on. When it is off, the
   * gateway rejects the creation of subscriptions through this API. Off by default.
   */
  @Column(name = "subscriptions_enabled", nullable = false)
  private boolean subscriptionsEnabled;

  /**
   * "Enable data writes" (AC-50, AC-51). Only an NGSI_LD API can have it on. When it is off, the
   * gateway rejects the write operations on entities through this API. Off by default.
   */
  @Column(name = "writes_enabled", nullable = false)
  private boolean writesEnabled;

  /**
   * The allowlist of notification targets (AC-49, R-49): URL patterns that client subscriptions
   * through this API can notify. Only an NGSI_LD API can have entries. Empty by default: then no
   * subscription is possible until the Data Owner adds a target.
   */
  @Column(name = "notification_allowlist", nullable = false, columnDefinition = "text[]")
  @Builder.Default
  private List<String> notificationAllowlist = new ArrayList<>();

  /**
   * Populated by the saga result handler after release; null before release and after unrelease.
   */
  @Column(name = "route_id")
  private String routeId;
}
