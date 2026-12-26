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
package inetsoft.sree.internal;

import inetsoft.report.LibManager;
import inetsoft.report.LibManagerProvider;
import inetsoft.sree.RepletRegistryManager;
import inetsoft.sree.security.*;
import inetsoft.sree.web.dashboard.DashboardManager;
import inetsoft.sree.web.dashboard.DashboardRegistryManager;
import inetsoft.test.*;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.XRepository;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.viewsheet.DefaultSheetExtensionSupport;
import inetsoft.uql.viewsheet.SheetExtensionSupport;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.util.*;
import inetsoft.util.dep.XAsset;
import inetsoft.web.admin.deploy.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.sql.Timestamp;
import java.util.*;
import java.util.jar.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #85571: the entry properties and alias of a sheet live on its entry in the parent folder,
 * not in the sheet XML, so an export and import dropped them, and an import that overwrote a
 * sheet replaced its entry with one that did not have them. The properties that the sheet
 * extension declares as portable travel in the jar info.
 *
 * <p>Uses a real export jar and the real asset repository.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class,
                                  DeployManagerServiceEntryPropertiesImportTest.Beans.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class DeployManagerServiceEntryPropertiesImportTest {
   private static final String VS_MARK = "testVsMark";
   private static final String WS_MARK = "testWsMark";
   // not declared by the extension, so it must not travel
   private static final String OTHER = "testOther";
   private static final String VALUE = "public <&\"> value";

   private AssetRepository repository;
   private SRPrincipal admin;
   private XPrincipal importer;
   private DeployManagerService service;
   private String orgId;
   private final List<AssetEntry> cleanup = new ArrayList<>();
   private AssetEntry vsEntry;
   private AssetEntry wsEntry;

   @BeforeEach
   void setUp() throws Exception {
      AssetRepository.IGNORE_PERM.set(true);
      repository = AssetUtil.getAssetRepository(false);
      orgId = OrganizationManager.getInstance().getCurrentOrgID();
      admin = new SRPrincipal(new IdentityID("admin", orgId),
                              new IdentityID[] { new IdentityID("Administrator", null) },
                              new String[0], orgId, 1L);

      SecurityEngine securityEngine = mock(SecurityEngine.class);
      when(securityEngine.checkPermission(any(Principal.class), any(ResourceType.class),
                                          anyString(), any(ResourceAction.class))).thenReturn(true);
      LibManagerProvider libManagerProvider = mock(LibManagerProvider.class);
      when(libManagerProvider.getManager(any(Principal.class))).thenReturn(mock(LibManager.class));
      service = new DeployManagerService(
         securityEngine, mock(DependencyHandler.class), mock(DataSourceRegistry.class),
         mock(DashboardRegistryManager.class), libManagerProvider,
         mock(DashboardManager.class), mock(XRepository.class),
         FileSystemService.getInstance(), mock(DataSpace.class),
         mock(EmbeddedTableStorage.class), mock(RepletRegistryManager.class));

      importer = new SRPrincipal(new IdentityID("orgadmin", orgId), new IdentityID[0],
                                 new String[0], orgId, 2L);

      vsEntry = entry(AssetEntry.Type.VIEWSHEET, "vs85571");
      wsEntry = entry(AssetEntry.Type.WORKSHEET, "ws85571");
      save(vsEntry, new Viewsheet(), "My Chart", VS_MARK);
      save(wsEntry, new Worksheet(), null, WS_MARK);
   }

   @AfterEach
   void tearDown() throws Exception {
      try {
         for(AssetEntry entry : cleanup) {
            if(repository.containsEntry(entry)) {
               repository.removeSheet(entry, null, true);
            }
         }
      }
      finally {
         cleanup.clear();
         AssetRepository.IGNORE_PERM.remove();
      }
   }

   @Test
   void freshImportRestoresPropertiesAndAlias() throws Exception {
      byte[] jar = export();
      remove();

      importJar(jar, false, null);

      assertMarked(vsEntry, wsEntry);
      assertNull(stored(vsEntry).getProperty(OTHER));
   }

   @Test
   void overwriteImportKeepsPropertiesAndAlias() throws Exception {
      byte[] jar = export();

      importJar(jar, true, null);

      assertMarked(vsEntry, wsEntry);
   }

   @Test
   void overwriteFromArchiveWithoutThePropertiesKeepsTheStoredOnes() throws Exception {
      byte[] jar = rewrite(export(), (name, text) -> {
         assertTrue(!name.equals("JarFileInfo.xml") || text.contains("<entryProperties>"), text);
         return text.replaceAll("(?s)<entryProperties>.*?</entryProperties>", "");
      });

      importJar(jar, true, null);

      assertMarked(vsEntry, wsEntry);
      // nothing but the declared properties is taken from the overwritten entry
      assertNull(stored(vsEntry).getProperty(OTHER));
   }

   @Test
   void importWithoutOverwriteChangesNothing() throws Exception {
      byte[] jar = export();
      save(vsEntry, new Viewsheet(), "Changed", VS_MARK);
      AssetEntry changed = stored(vsEntry);
      changed.setProperty(VS_MARK, "changed");
      repository.setSheet(changed, new Viewsheet(), admin, true);

      importJar(jar, false, null);

      assertEquals("changed", stored(vsEntry).getProperty(VS_MARK));
      assertEquals("Changed", stored(vsEntry).getAlias());
   }

   @Test
   void organizationAdminImportFromAnotherOrganizationRestoresPropertiesAndAlias()
      throws Exception
   {
      byte[] jar = rewrite(export(), (name, text) -> text.replace(orgId, "otherorg"));
      remove();

      importJar(jar, false, null);

      assertMarked(vsEntry, wsEntry);
   }

   @Test
   void importIntoTargetFolderRestoresPropertiesAndAlias() throws Exception {
      byte[] jar = export();
      remove();
      AssetEntry target = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.REPOSITORY_FOLDER, "target85571", null);
      AssetEntry vsTarget = entry(AssetEntry.Type.VIEWSHEET, "target85571/vs85571");
      AssetEntry wsTarget = entry(AssetEntry.Type.WORKSHEET, "target85571/ws85571");

      importJar(jar, false, new ImportTargetFolderInfo(target, true));

      assertMarked(vsTarget, wsTarget);
   }

   private AssetEntry entry(AssetEntry.Type type, String path) {
      AssetEntry entry =
         new AssetEntry(AssetRepository.GLOBAL_SCOPE, type, path, null, orgId);
      cleanup.add(entry);
      return entry;
   }

   private void save(AssetEntry entry, AbstractSheet sheet, String alias, String mark)
      throws Exception
   {
      AssetEntry saved = (AssetEntry) entry.clone();
      saved.setAlias(alias);
      saved.setProperty(mark, VALUE);
      saved.setProperty(OTHER, "other");
      repository.setSheet(saved, sheet, admin, true);
   }

   private AssetEntry stored(AssetEntry entry) throws Exception {
      return DeployUtil.getStoredEntry(entry);
   }

   private void assertMarked(AssetEntry vs, AssetEntry ws) throws Exception {
      AssetEntry storedVs = stored(vs);
      AssetEntry storedWs = stored(ws);
      assertNotNull(storedVs, "viewsheet not imported");
      assertNotNull(storedWs, "worksheet not imported");
      assertEquals(VALUE, storedVs.getProperty(VS_MARK));
      assertEquals("My Chart", storedVs.getAlias());
      assertEquals(VALUE, storedWs.getProperty(WS_MARK));
   }

   private void remove() throws Exception {
      repository.removeSheet(vsEntry, null, true);
      repository.removeSheet(wsEntry, null, true);
      assertNull(stored(vsEntry));
   }

   private byte[] export() throws Exception {
      PartialDeploymentJarInfo.SelectedAsset selected =
         new PartialDeploymentJarInfo.SelectedAsset();
      selected.setType("VIEWSHEET");
      selected.setPath(vsEntry.getPath());
      selected.setUser(new IdentityID(XAsset.NULL, orgId));
      PartialDeploymentJarInfo.RequiredAsset required =
         new PartialDeploymentJarInfo.RequiredAsset();
      required.setType("WORKSHEET");
      required.setPath(wsEntry.getPath());
      required.setUser(null);
      required.setRequiredBy(vsEntry.getPath());
      required.setTypeDescription("Worksheet");

      PartialDeploymentJarInfo info = new PartialDeploymentJarInfo(
         "export85571", new Timestamp(System.currentTimeMillis()), true,
         new ArrayList<>(List.of(selected)), new ArrayList<>(List.of(required)));
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      DeployUtil.createExport(info, out);
      return out.toByteArray();
   }

   private void importJar(byte[] jar, boolean overwriting, ImportTargetFolderInfo target)
      throws Exception
   {
      List<String> order = new ArrayList<>();
      Map<String, String> names = new HashMap<>();
      String folder = DeployManagerService.setJarFile(
         new ByteArrayInputStream(jar), order, names, true);
      PartialDeploymentJarInfo jarInfo = DeployManagerService.getInfo(folder, false);
      FileSystemService.getInstance().getFile(folder, "JarFileInfo.xml").delete();
      DeploymentInfo info = new DeploymentInfo(jarInfo, names, folder);
      List<String> failed = new ArrayList<>();

      service.importAssets(overwriting, order, info, false, importer, new ArrayList<>(), null,
                           failed, target, new ArrayList<>());

      assertTrue(failed.isEmpty(), failed.toString());
   }

   private interface Rewrite {
      String apply(String name, String text);
   }

   /** Rewrites the names and the text of the entries of a jar. */
   private static byte[] rewrite(byte[] jar, Rewrite rewrite) throws IOException {
      ByteArrayOutputStream bytes = new ByteArrayOutputStream();

      try(JarInputStream in = new JarInputStream(new ByteArrayInputStream(jar));
          JarOutputStream out = new JarOutputStream(bytes))
      {
         JarEntry entry;

         while((entry = in.getNextJarEntry()) != null) {
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            out.putNextEntry(new JarEntry(rewrite.apply("", entry.getName())));
            out.write(rewrite.apply(entry.getName(), text).getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
         }
      }

      return bytes.toByteArray();
   }

   @Configuration
   static class Beans {
      @Bean
      SheetExtensionSupport sheetExtensionSupport() {
         return new DefaultSheetExtensionSupport() {
            @Override
            public Set<String> getPortableEntryProperties() {
               return Set.of(VS_MARK, WS_MARK);
            }
         };
      }
   }
}
