/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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
package inetsoft.web.admin.presentation;

import inetsoft.report.composition.execution.AssetDataCache;
import inetsoft.sree.SreeEnv;
import inetsoft.util.Tool;
import inetsoft.util.audit.ActionRecord;
import inetsoft.web.admin.presentation.model.PresentationTimeSettingsModel;
import inetsoft.web.viewsheet.Audited;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;

@Service
public class PresentationTimeSettingsService {

   public PresentationTimeSettingsModel getModel(boolean globalProperty) {
      return PresentationTimeSettingsModel.builder()
         .weekStart(SreeEnv.getProperty("week.start", false, !globalProperty))
         .scheduleTime12Hours(Boolean.parseBoolean(SreeEnv.getProperty("schedule.time.12hours", false, !globalProperty)))
         .build();
   }

   @Audited(
      actionName = ActionRecord.ACTION_NAME_EDIT,
      objectName = "Presentation-Time Setting",
      objectType = ActionRecord.OBJECT_TYPE_EMPROPERTY
   )
   public void setModel(PresentationTimeSettingsModel model, boolean globalSettings) throws IOException {
      SreeEnv.setProperty("week.start", model.weekStart(), !globalSettings);
      SreeEnv.setProperty("schedule.time.12hours", model.scheduleTime12Hours()+"", !globalSettings);
      SreeEnv.save();
      clearWeekStartDependentCaches();
   }

   @Audited(
      actionName = ActionRecord.ACTION_NAME_EDIT,
      objectName = "Presentation-Time Setting",
      objectType = ActionRecord.OBJECT_TYPE_EMPROPERTY
   )
   public void resetSettings(boolean globalSettings) throws IOException {
      SreeEnv.resetProperty("week.start", !globalSettings);
      SreeEnv.resetProperty("schedule.time.12hours", !globalSettings);
      SreeEnv.save();
      clearWeekStartDependentCaches();
   }

   /**
    * Discard what depends on the week start: the parsed week start, and the cached worksheet
    * data. The week of year group is pushed to SQL with the week start as a literal (the
    * week_part function of sqlhelper.xml), and the data cache key does not include the week
    * start, so data cached under the old week start would otherwise be served until it expires.
    */
   private void clearWeekStartDependentCaches() {
      Tool.clearWeekStartCache();

      try {
         AssetDataCache.getCache().clearCache();
      }
      catch(Exception e) {
         LOG.warn("Failed to clear the worksheet data cache after the week start changed", e);
      }
   }

   private static final Logger LOG =
      LoggerFactory.getLogger(PresentationTimeSettingsService.class);
}
