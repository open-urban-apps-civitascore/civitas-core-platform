package de.civitascore.portal.modelregistry;

/**
 * Change class of a new model version. A user chooses it when creating or duplicating a data
 * structure version; a changed published structure revises its minor.
 */
public enum VersionBump {
  MAJOR,
  MINOR
}
