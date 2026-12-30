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

import inetsoft.uql.viewsheet.internal.kpicard.KpiCardData;
import inetsoft.util.script.graal.ScriptScope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;

/**
 * The columns of the row a KPI card shows, in a script. A column the row doesn't have reads as
 * null, and none can be replaced.
 */
public class KpiCardFieldScriptable implements ScriptScope {
   KpiCardFieldScriptable(TextVSAScriptable text) {
      this.text = text;
   }

   @Override
   public Object getMember(String name) {
      KpiCardData data = text.getInfo().getCardData();

      // without a row, no column can be called unknown
      if(data != null && !data.fields().isEmpty() && !data.fields().containsKey(name) &&
         reported.size() < MAX_REPORTS && reported.add(name))
      {
         LOG.warn("{} has no column named {}", text.getAssembly(), name);
      }

      return text.getInfo().getCardField(name);
   }

   @Override
   public boolean hasMember(String name) {
      KpiCardData data = text.getInfo().getCardData();
      return data != null && data.fields().containsKey(name);
   }

   @Override
   public boolean isMissingMemberNull() {
      return true;
   }

   @Override
   public void putMember(String name, Object value) {
      LOG.debug("{} ignores a write to field['{}']", text.getAssembly(), name);
   }

   @Override
   public Object[] getMemberKeys() {
      KpiCardData data = text.getInfo().getCardData();
      return data == null ? new Object[0] : data.fields().keySet().toArray();
   }

   private final TextVSAScriptable text;
   private final Set<String> reported = Collections.synchronizedSet(new HashSet<>());
   private static final int MAX_REPORTS = 100;
   private static final Logger LOG = LoggerFactory.getLogger(KpiCardFieldScriptable.class);
}
