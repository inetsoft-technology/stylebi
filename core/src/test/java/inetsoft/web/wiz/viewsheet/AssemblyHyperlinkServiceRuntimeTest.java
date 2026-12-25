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

package inetsoft.web.wiz.viewsheet;

import inetsoft.report.Hyperlink;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.web.composer.model.vs.HyperlinkDialogModel;
import inetsoft.web.composer.vs.dialog.HyperlinkDialogService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.security.Principal;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #82738: {@link AssemblyHyperlinkService#setOnRuntime} and {@link
 * AssemblyHyperlinkService#readOnRuntime}, the runtime-addressed forms the wiz chat endpoints use.
 * They must validate exactly as the paired {@code set}/{@code read} do, never touch the pairing
 * session service, and resolve a viewsheet target against the runtime's own repository.
 */
@Tag("core")
class AssemblyHyperlinkServiceRuntimeTest {
   private ViewsheetSessionService sessions;
   private HyperlinkDialogService links;
   private AssetRepository repository;
   private RuntimeViewsheet rvs;
   private AssemblyHyperlinkService service;
   private final Principal user = () -> "admin";

   @BeforeEach
   void setUp() throws Exception {
      sessions = mock(ViewsheetSessionService.class);
      links = mock(HyperlinkDialogService.class);
      repository = mock(AssetRepository.class);
      rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(mock(Viewsheet.class));
      when(rvs.getID()).thenReturn("rt1");
      when(rvs.getAssetRepository()).thenReturn(repository);
      when(repository.containsEntry(any())).thenReturn(true);
      when(links.getHyperlinkDialogModel(anyString(), anyString(), any(), any(), any(),
                                         anyBoolean(), anyBoolean(), anyBoolean(), anyBoolean(),
                                         any(Principal.class)))
         .thenReturn(new HyperlinkDialogModel());
      service = new AssemblyHyperlinkService(sessions, links);
   }

   private static Map<String, Object> link(Object... pairs) {
      Map<String, Object> link = new LinkedHashMap<>();

      for(int i = 0; i < pairs.length; i += 2) {
         link.put((String) pairs[i], pairs[i + 1]);
      }

      return link;
   }

   private HyperlinkDialogModel posted() throws Exception {
      ArgumentCaptor<HyperlinkDialogModel> captor =
         ArgumentCaptor.forClass(HyperlinkDialogModel.class);
      verify(links).setHyperlinkDialogModel(eq("rt1"), eq("Chart1"), captor.capture(),
                                            anyString(), any(Principal.class), any());
      return captor.getValue();
   }

   @Test
   void writesAWebLinkWithoutAPairingSession() throws Exception {
      service.setOnRuntime(rvs, "rt1", null, user, "Chart1", null,
                           link("linkType", "web", "webLink", "https://example.com"), "");

      HyperlinkDialogModel model = posted();
      assertEquals(Hyperlink.WEB_LINK, model.getLinkType());
      assertEquals("https://example.com", model.getWebLink());
      assertTrue(model.isRejectDerivedMeasure());
      verifyNoInteractions(sessions);
   }

   @Test
   void resolvesAViewsheetTargetAgainstTheRuntimesRepository() throws Exception {
      service.setOnRuntime(rvs, "rt1", null, user, "Chart1", null,
                           link("linkType", "viewsheet", "assetLinkPath", "Reports/Detail"), "");

      assertEquals(Hyperlink.VIEWSHEET_LINK, posted().getLinkType());
      verify(repository, atLeastOnce()).containsEntry(any());
      verifyNoInteractions(sessions);
   }

   @Test
   void refusesAnInvalidLinkBeforeTouchingTheRuntime() throws Exception {
      assertThrows(IllegalArgumentException.class, () -> service.setOnRuntime(
         rvs, "rt1", null, user, "Chart1", null, link("linkType", "ftp"), ""));
      assertThrows(IllegalArgumentException.class, () -> service.setOnRuntime(
         rvs, "rt1", null, user, "Chart1", null, link("linkType", "web"), ""));

      verify(links, never()).setHyperlinkDialogModel(any(), any(), any(), any(), any(), any());
   }

   @Test
   void clearingNeedsNoDestination() throws Exception {
      service.setOnRuntime(rvs, "rt1", null, user, "Chart1", null, link("linkType", "none"), "");

      assertEquals(HyperlinkDialogService.NONE, posted().getLinkType());
   }

   @Test
   void readsWithoutAPairingSession() throws Exception {
      Map<String, Object> out = service.readOnRuntime(rvs, user, "Chart1", null);

      assertNotNull(out.get("linkType"));
      verifyNoInteractions(sessions);
   }
}
