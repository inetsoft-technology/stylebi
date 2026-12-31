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
package inetsoft.report.script.viewsheet;

import inetsoft.uql.viewsheet.internal.kpicard.KpiCardNames;
import inetsoft.util.script.graal.ScriptScope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The values of a KPI card, in a script. A value that is missing is null, and none can be
 * replaced.
 */
public class KpiCardScriptable implements ScriptScope {
   KpiCardScriptable(TextVSAScriptable text) {
      this.text = text;
   }

   @Override
   public Object getMember(String name) {
      return hasMember(name) ? text.getInfo().getCardValue(name) : null;
   }

   @Override
   public boolean hasMember(String name) {
      return KpiCardNames.VALUES.contains(name);
   }

   @Override
   public void putMember(String name, Object value) {
      LOG.debug("{} ignores a write to card.{}", text.getAssembly(), name);
   }

   @Override
   public Object[] getMemberKeys() {
      return KpiCardNames.VALUES.toArray();
   }

   private final TextVSAScriptable text;
   private static final Logger LOG = LoggerFactory.getLogger(KpiCardScriptable.class);
}
