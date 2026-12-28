package de.civitascore.portal.service;

import static org.assertj.core.api.Assertions.assertThat;

import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.entity.DataSource;
import de.civitascore.portal.model.entity.DataStructure;
import jakarta.persistence.Entity;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToOne;
import java.lang.reflect.Field;
import java.lang.reflect.ParameterizedType;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.util.ClassUtils;

/**
 * Finds each entity that references something that an uninstall removes, and compares it with the
 * two lists below. The database does not show that the uninstall removes the work of a user: a new
 * entity below a Dataset goes away without a message.
 *
 * <p>If this test fails after a change of the entities, decide what an uninstall does with the new
 * reference. Either {@link UninstallGuard} refuses the uninstall when the use case did not create
 * the referrer, or the referrer goes with what it references. Then add the reference to the list.
 *
 * <p>The test sees only associations between entities. It does not see an id in a plain column, and
 * it does not see an artifact that only Model Forge has, for example a Mapping.
 */
class UninstallGuardCoverageTest {

  /** What the uninstall removes by itself. All other removals follow from these three. */
  private static final Set<Class<?>> REMOVED =
      Set.of(DataSet.class, DataSource.class, DataStructure.class);

  /** The guard refuses the uninstall if the use case did not create the referrer. */
  private static final Set<String> CHECKED_BY_THE_GUARD =
      Set.of(
          "Dashboard.dataSet",
          "DataSink.dataSet",
          "DataSource.dataStructureVersion",
          "DataStructureVersion.dataStructure",
          "Layer.dataSet",
          "NamedApi.dataSet",
          "Pipeline.dataSet",
          "Pipeline.dataSources",
          "Style.dataSet");

  /** The referrer goes with what it references, also if the use case did not create it. */
  private static final Set<String> GOES_WITH_WHAT_IT_REFERENCES =
      Set.of(
          // The rights on an artifact, as for each other deletion.
          "Assignment.dataSource",
          "Assignment.dataStructure",
          "Assignment.dataset",
          // Both ends are in the same Dataset, and the guard checks each of them.
          "DataSink.pipelines",
          "Layer.alternativeStyles",
          "Layer.defaultStyle",
          "Layer.namedApi",
          "Layer.table",
          // The last known state of a Pipeline.
          "PipelineRuntimeStatus.pipeline",
          // The parts of a Data sink. They hold no data before the first release, and the guard
          // refuses a Dataset with infrastructure.
          "DataSinkEntityType.dataSet",
          "DataSinkEntityType.dataSink",
          "DataSinkTable.dataSet",
          "DataSinkTable.dataSink");

  @Test
  void eachReferenceToARemovedEntity_isCheckedOrGoesWithIt() {
    Set<String> known = new TreeSet<>(CHECKED_BY_THE_GUARD);
    known.addAll(GOES_WITH_WHAT_IT_REFERENCES);

    assertThat(referencesToRemovedEntities()).isEqualTo(known);
  }

  /**
   * The owning associations to an entity that the uninstall removes, directly or because the entity
   * references a removed one.
   */
  private static Set<String> referencesToRemovedEntities() {
    Set<Class<?>> removed = new HashSet<>(REMOVED);
    Set<String> references = new TreeSet<>();
    boolean found = true;
    while (found) {
      found = false;
      for (Class<?> entity : entities()) {
        for (Field field : fieldsOf(entity)) {
          if (ownsAssociation(field) && removed.contains(targetOf(field))) {
            found |= references.add(entity.getSimpleName() + "." + field.getName());
            found |= removed.add(entity);
          }
        }
      }
    }
    return references;
  }

  private static List<Class<?>> entities() {
    ClassPathScanningCandidateComponentProvider scanner =
        new ClassPathScanningCandidateComponentProvider(false);
    scanner.addIncludeFilter(new AnnotationTypeFilter(Entity.class));
    List<Class<?>> entities = new ArrayList<>();
    scanner
        .findCandidateComponents(DataSet.class.getPackageName())
        .forEach(bean -> entities.add(ClassUtils.resolveClassName(bean.getBeanClassName(), null)));
    return entities;
  }

  /** The fields of the entity and of its base classes, for example {@code dataSet}. */
  private static List<Field> fieldsOf(Class<?> entity) {
    List<Field> fields = new ArrayList<>();
    for (Class<?> type = entity; type != null; type = type.getSuperclass()) {
      fields.addAll(List.of(type.getDeclaredFields()));
    }
    return fields;
  }

  private static boolean ownsAssociation(Field field) {
    OneToOne oneToOne = field.getAnnotation(OneToOne.class);
    ManyToMany manyToMany = field.getAnnotation(ManyToMany.class);
    return field.isAnnotationPresent(ManyToOne.class)
        || (oneToOne != null && oneToOne.mappedBy().isEmpty())
        || (manyToMany != null && manyToMany.mappedBy().isEmpty());
  }

  private static Class<?> targetOf(Field field) {
    return field.getGenericType() instanceof ParameterizedType collection
        ? (Class<?>) collection.getActualTypeArguments()[0]
        : field.getType();
  }
}
