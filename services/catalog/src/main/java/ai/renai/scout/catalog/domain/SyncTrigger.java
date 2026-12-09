// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

/**
 * What started a {@link CatalogSync}: the daily schedule of the service ({@code SCHEDULED}) or a
 * maintainer through the management port ({@code MANUAL}).
 */
public enum SyncTrigger {
  SCHEDULED,
  MANUAL
}
