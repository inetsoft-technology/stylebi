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
package inetsoft.web.portal.controller.database;

import inetsoft.test.*;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.erm.*;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.web.portal.model.database.PhysicalTableModel;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.reflect.Method;
import java.util.Enumeration;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #83483: renaming a table alias in a physical model rewrites the attribute tables of the
 * logical models that use it. That write must stamp the model, or a logical model editor opened
 * before the rename passes the stale-save check (Bug #83259) and writes the old alias back.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class PhysicalAliasRenameStampsLogicalModelTest {
   @Test
   void renamedAliasStampsTheRewrittenModel() throws Exception {
      XLogicalModel lm = model("zz_al1");
      lm.setLastModified(1000L);

      XLogicalModel written = rename(lm, "zz_al1", "zz_al2");

      assertEquals("zz_al2", attribute(written).getTable());
      assertTrue(written.getLastModified() > 1000L, "rewritten model must be stamped");
   }

   @Test
   void unrelatedModelIsNotStamped() throws Exception {
      XLogicalModel lm = model("other");
      lm.setLastModified(1000L);

      XLogicalModel written = rename(lm, "zz_al1", "zz_al2");

      assertEquals("other", attribute(written).getTable());
      assertEquals(1000L, written.getLastModified());
   }

   private static XLogicalModel model(String table) {
      // the data source is that of the owning data model, which is not under test
      XLogicalModel lm = spy(new XLogicalModel("LM"));
      doReturn("DS").when(lm).getDataSource();
      XEntity entity = new XEntity("E1");
      entity.addAttribute(new XAttribute("ID", table, "ID"));
      lm.addEntity(entity);
      return lm;
   }

   private static XAttribute attribute(XLogicalModel lm) {
      Enumeration<XEntity> entities = lm.getEntities();
      assertTrue(entities.hasMoreElements());
      Enumeration<XAttribute> attributes = entities.nextElement().getAttributes();
      assertTrue(attributes.hasMoreElements());
      return attributes.nextElement();
   }

   private static XLogicalModel rename(XLogicalModel lm, String oldAlias, String newAlias)
      throws Exception
   {
      DataSourceRegistry registry = mock(DataSourceRegistry.class);
      PhysicalModelManagerService service =
         new PhysicalModelManagerService(null, null, null, null, null, registry, null, null);
      PhysicalTableModel table = new PhysicalTableModel();
      table.setOldAlias(oldAlias);
      table.setAlias(newAlias);

      Method m = PhysicalModelManagerService.class.getDeclaredMethod(
         "renameAttribute", XLogicalModel.class, PhysicalTableModel.class);
      m.setAccessible(true);
      m.invoke(service, lm, table);

      ArgumentCaptor<XLogicalModel> captor = ArgumentCaptor.forClass(XLogicalModel.class);
      verify(registry).updateObject(anyString(), anyString(), eq(AssetEntry.Type.LOGIC_MODEL),
                                    captor.capture());
      return captor.getValue();
   }
}
