package de.civitascore.portal.model.embedded;

/**
 * How the model of a data structure relates to a standard model from a repository. All versions of
 * a data structure share its type.
 */
public enum DataStructureType {
  /** Imported unchanged from a repository of standard models. */
  STANDARD,
  /** Imported from a repository of standard models, then changed. */
  ADAPTED,
  /** Built on the platform. */
  CUSTOM
}
