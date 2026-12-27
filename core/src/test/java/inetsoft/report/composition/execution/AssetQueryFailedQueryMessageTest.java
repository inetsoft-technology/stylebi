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
package inetsoft.report.composition.execution;

import inetsoft.report.internal.XNodeMetaTable;
import inetsoft.uql.jdbc.QueryTimeLimitException;
import inetsoft.util.MessageException;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.sql.SQLException;

import static org.mockito.Mockito.*;

/**
 * Bug #85469. The cause recorded on a failed live query keeps that the query timed out.
 */
@Tag("core")
class AssetQueryFailedQueryMessageTest {
   @Test
   void timeLimitIsRecordedInsteadOfTheDriverCancelMessage() {
      AssetQuery query = mock(AssetQuery.class, CALLS_REAL_METHODS);
      XNodeMetaTable table = mock(XNodeMetaTable.class);
      SQLException driver = new SQLException("canceling statement due to user request", "57014");
      Exception failure =
         new MessageException("Query timeout: Chart1", new QueryTimeLimitException(driver, 30));

      ReflectionTestUtils.invokeMethod(query, "setFailedQueryMessage", table, failure);

      verify(table).setFailedQueryMessage(
         "Query timed out after 30 seconds (Query Design Time Timeout)");
   }
}
