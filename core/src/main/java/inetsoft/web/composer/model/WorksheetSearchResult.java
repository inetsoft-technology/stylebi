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
package inetsoft.web.composer.model;

import inetsoft.uql.asset.AssetEntry;

import java.util.List;

/**
 * Bug #86431: the answer of a worksheet Insert tab search.
 *
 * @param hits          the items below the open level, in order.
 * @param more          <tt>true</tt> if there were more than fit.
 * @param tablesMissing <tt>true</tt> if some database's table names are not held.
 * @param signIn        the sources not searched because they need a sign-in or variables.
 * @param notConnected  the databases that could not be connected to.
 * @param timedOut      <tt>true</tt> if the search stopped before it checked everything.
 */
public record WorksheetSearchResult(List<Hit> hits, boolean more, boolean tablesMissing,
                                    List<String> signIn, List<String> notConnected,
                                    boolean timedOut)
{
   /** An item and the levels between the open level and it. */
   public record Hit(TreeNodeModel node, List<Ancestor> ancestors) {
   }

   public record Ancestor(AssetEntry entry, String label) {
   }
}
