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
package inetsoft.web.composer;

import inetsoft.test.*;
import inetsoft.util.AlwaysShownMessageException;
import inetsoft.util.MessageException;
import inetsoft.util.log.LogManager;
import inetsoft.web.viewsheet.command.MessageCommand;
import inetsoft.web.viewsheet.model.RuntimeViewsheetRef;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Bug #82270: a refused edit must tell the user why every time, while an ordinary message
 * exception repeated within 10 seconds is still shown once.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ComposerControllerErrorHandlerRepeatTest {
   private ComposerControllerErrorHandler handler(String runtimeId) {
      ComposerControllerErrorHandler handler = new ComposerControllerErrorHandler();
      RuntimeViewsheetRef ref = mock(RuntimeViewsheetRef.class);
      when(ref.getRuntimeId()).thenReturn(runtimeId);
      handler.setRuntimeViewsheetRef(ref);
      handler.setLogManager(mock(LogManager.class));
      return handler;
   }

   @Test
   void alwaysShownMessageIsSentEveryTime() {
      ComposerControllerErrorHandler handler = handler("repeat-test-1");
      CommandDispatcher dispatcher = mock(CommandDispatcher.class);

      handler.handleMessageException(new AlwaysShownMessageException("refused"), dispatcher);
      handler.handleMessageException(new AlwaysShownMessageException("refused"), dispatcher);

      verify(dispatcher, times(2)).sendCommand(any(MessageCommand.class));
   }

   @Test
   void ordinaryRepeatedMessageIsStillSuppressed() {
      ComposerControllerErrorHandler handler = handler("repeat-test-2");
      CommandDispatcher dispatcher = mock(CommandDispatcher.class);

      handler.handleMessageException(new MessageException("same"), dispatcher);
      handler.handleMessageException(new MessageException("same"), dispatcher);

      verify(dispatcher, times(1)).sendCommand(any(MessageCommand.class));
   }
}
