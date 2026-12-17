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
package inetsoft.web.composer.vs.richtitle;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The message a failing title expression shows the author.
 */
@Tag("core")
class RichTitleEvaluationMessageTest {
   @Test
   void scriptMessages() {
      String wrapper = "Script execution error in assembly: Chart1\nTo fix: Define it.\n" +
         "Script failed:\nReferenceError: \"x\" is not defined.";
      Exception cause = new Exception("ReferenceError: \"x\" is not defined.");

      assertEquals("ReferenceError: \"x\" is not defined. To fix: Define it.",
                   RichTitleEvaluation.scriptMessage(new Exception(wrapper, cause)));
      assertEquals("line1", RichTitleEvaluation.scriptMessage(
         new Exception("Script execution error in assembly: Chart1", new Exception("line1\nline2"))));
      assertEquals("a".repeat(200) + "…", RichTitleEvaluation.scriptMessage(
         new Exception("Script execution error in assembly: Chart1",
                       new Exception("a".repeat(300)))));
      assertNull(RichTitleEvaluation.scriptMessage(new Exception()));
      assertNull(RichTitleEvaluation.scriptMessage(
         new Exception("Script execution error in assembly: Chart1", new Exception())));
      assertEquals("boom", RichTitleEvaluation.scriptMessage(new Exception("boom")));
   }

   @Test
   void aWrappedWrapperIsFound() {
      Exception inner = new Exception("Script execution error in assembly: Chart1\n" +
                                         "Script failed:\nbad", new Exception("bad"));

      assertEquals("bad", RichTitleEvaluation.scriptMessage(
         new RuntimeException("Sandbox failed", inner)));
   }
}
