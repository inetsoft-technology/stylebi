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
package inetsoft.uql.viewsheet.internal;

import inetsoft.test.*;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.internal.richtitle.TextRun;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static inetsoft.report.composition.execution.RichTitleTestHost.title;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Renaming an assembly in the title of any titled assembly.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class TitleInfoRenameTest {
   @Test
   void aRenameKeepsTheDateComparisonCalls() {
      TextRun compared = new TextRun("title", "=Sales.dateComparison.change('Sum(Sales)')");
      TextRun plain = new TextRun("r2", "=Sales.value");
      TitleInfo info = new TitleInfo("=Sales.value");
      info.setRichTitle(title(compared, plain));

      info.renameDepended("Sales", "Orders", new Viewsheet());

      assertEquals("=Orders.dateComparison.change('Sum(Sales)')", compared.getValue().getDValue());
      assertEquals("=Orders.value", plain.getValue().getDValue());
      assertEquals("=Orders.value", info.getTitleValue());
   }

   @Test
   void aRenameWorksWithoutARichTitle() {
      TitleInfo info = new TitleInfo("=Sales.value");

      info.renameDepended("Sales", "Orders", new Viewsheet());

      assertEquals("=Orders.value", info.getTitleValue());
   }
}
