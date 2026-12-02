package de.civitascore.portal.security;

import de.civitascore.portal.model.entity.Dashboard;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.security.ScopeAccessAuthorizer.DashboardEditScopes;
import de.civitascore.portal.util.ResourceNotFoundException;
import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Component;

/**
 * Hides dashboards that CORE has not published ({@code released = false}) from callers who may only
 * read dashboards. A caller who may edit the dashboards of the dataset ({@code
 * DATASET_DASHBOARD_UPDATE}) also sees the drafts. The dashboard service applies the same rule
 * through OPA.
 */
@Component
@RequiredArgsConstructor
public class DashboardVisibility {

  private final ScopeAccessAuthorizer scopeAccessAuthorizer;

  /** Restricts a dashboard query to the dashboards that the caller may see. */
  public Specification<Dashboard> visible(Specification<Dashboard> spec) {
    Specification<Dashboard> visible = visibleSpec(scopeAccessAuthorizer.dashboardEditScopes());
    return spec == null ? visible : spec.and(visible);
  }

  /**
   * Returns the dashboard when the caller may see it.
   *
   * @throws ResourceNotFoundException for a draft that the caller may not edit, so that its
   *     existence stays hidden
   */
  public Dashboard requireVisible(Dashboard dashboard) {
    if (dashboard.isReleased() || canEdit(scopeAccessAuthorizer.dashboardEditScopes(), dashboard)) {
      return dashboard;
    }
    throw new ResourceNotFoundException(Dashboard.class.getSimpleName(), dashboard.getId());
  }

  static Specification<Dashboard> visibleSpec(DashboardEditScopes editScopes) {
    return (root, query, cb) -> {
      if (editScopes.tenantWide()) {
        return cb.conjunction();
      }
      List<Predicate> allowed = new ArrayList<>();
      allowed.add(cb.isTrue(root.get("released")));
      if (!editScopes.datasetIds().isEmpty()) {
        allowed.add(root.get("dataSet").get("id").in(editScopes.datasetIds()));
      }
      if (!editScopes.poolIds().isEmpty()) {
        allowed.add(root.get("dataSet").get("dataPool").get("id").in(editScopes.poolIds()));
      }
      return cb.or(allowed.toArray(new Predicate[0]));
    };
  }

  /** Whether the edit scopes cover the dataset of the dashboard. */
  public static boolean canEdit(DashboardEditScopes editScopes, Dashboard dashboard) {
    if (editScopes.tenantWide()) {
      return true;
    }
    DataSet dataSet = dashboard.getDataSet();
    if (dataSet == null) {
      return false;
    }
    return editScopes.datasetIds().contains(dataSet.getId())
        || (dataSet.getDataPool() != null
            && editScopes.poolIds().contains(dataSet.getDataPool().getId()));
  }
}
