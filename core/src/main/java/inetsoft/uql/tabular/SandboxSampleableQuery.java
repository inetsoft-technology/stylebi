/*
 * This file is part of StyleBI.
 * Copyright (C) 2026  InetSoft Technology
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package inetsoft.uql.tabular;

/**
 * Marks a {@link TabularQuery} whose rows the external service's tabular probe may sample by running the built table
 * a second time, the way it samples a {@link SelectableTabularQuery} file target.
 *
 * <p>For a file that second run is free. For anything else it is one more read of the source, so a
 * connector opts in explicitly, and only when both of these hold:</p>
 * <ul>
 *    <li>its catalog's {@link TabularDatasetSchema#sampleable()} is {@code true} for the datasets
 *        whose {@code params} build this query, which is what makes the external service ask for sample rows; and</li>
 *    <li>its runtime bounds the read: it stops at the query's max rows (which the probe sets to the
 *        sample size), reads lazily so the reader's stop ends it, or reads one bounded unit (a
 *        single sheet, a search capped by its own size). A sample must never scan a whole
 *        collection or table.</li>
 * </ul>
 *
 * <p>A marker, not a method: a getter on a {@code TabularQuery} would be derived as a query
 * property and exposed as a parameter. The deployment's {@code rest.sample.rows} ceiling still
 * applies to these queries.</p>
 */
public interface SandboxSampleableQuery {
}
