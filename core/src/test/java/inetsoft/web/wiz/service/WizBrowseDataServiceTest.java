package inetsoft.web.wiz.service;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.uql.viewsheet.BindableVSAssembly;
import inetsoft.uql.viewsheet.DataVSAssembly;
import inetsoft.uql.viewsheet.TextVSAssembly;
import inetsoft.uql.viewsheet.VSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.web.wiz.binding.BindableFieldsService;
import inetsoft.web.wiz.binding.model.BindableField;
import inetsoft.web.wiz.binding.model.BindableTable;
import java.security.Principal;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

/**
 * Regression coverage for {@link WizBrowseDataService#resolveWorksheetTableName}, extracted from
 * the {@code browseData} fix that stopped the endpoint from silently returning an empty value
 * list for every column on every chart (it was passing the VS chart's own presentation name where
 * a worksheet table name was expected). Gates on {@code BindableVSAssembly} (not
 * {@code DataVSAssembly}) so both Data assemblies (Chart/Table/Crosstab) and Output assemblies
 * (Text/Gauge) resolve via their shared {@code getTableName()} accessor (bug 76368).
 */
@Tag("core")
class WizBrowseDataServiceTest {
   @Test
   void resolvesWorksheetTableNameFromDataAssembly() {
      ViewsheetService vsService = mock(ViewsheetService.class);
      Viewsheet vs = mock(Viewsheet.class);
      DataVSAssembly chartAssembly = mock(DataVSAssembly.class);

      when(vs.getAssembly("Chart1")).thenReturn(chartAssembly);
      when(chartAssembly.getTableName()).thenReturn("JOIN_SO_SOL");

      WizBrowseDataService service = new WizBrowseDataService(vsService, mock(BindableFieldsService.class));

      assertEquals("JOIN_SO_SOL", service.resolveWorksheetTableName(vs, "Chart1"));
   }

   @Test
   void resolvesWorksheetTableNameFromOutputAssembly() {
      ViewsheetService vsService = mock(ViewsheetService.class);
      Viewsheet vs = mock(Viewsheet.class);
      TextVSAssembly textAssembly = mock(TextVSAssembly.class);

      when(vs.getAssembly("Text1")).thenReturn(textAssembly);
      when(textAssembly.getTableName()).thenReturn("JOIN_SO_SOL");

      WizBrowseDataService service = new WizBrowseDataService(vsService, mock(BindableFieldsService.class));

      assertEquals("JOIN_SO_SOL", service.resolveWorksheetTableName(vs, "Text1"));
   }

   @Test
   void throwsWhenChartAssemblyMissing() {
      ViewsheetService vsService = mock(ViewsheetService.class);
      Viewsheet vs = mock(Viewsheet.class);
      when(vs.getAssembly("Chart1")).thenReturn(null);

      WizBrowseDataService service = new WizBrowseDataService(vsService, mock(BindableFieldsService.class));

      assertThrows(IllegalArgumentException.class,
                   () -> service.resolveWorksheetTableName(vs, "Chart1"));
   }

   @Test
   void throwsWhenChartAssemblyIsNotBindable() {
      ViewsheetService vsService = mock(ViewsheetService.class);
      Viewsheet vs = mock(Viewsheet.class);
      VSAssembly nonBindableAssembly = mock(VSAssembly.class);
      when(vs.getAssembly("Chart1")).thenReturn(nonBindableAssembly);

      WizBrowseDataService service = new WizBrowseDataService(vsService, mock(BindableFieldsService.class));

      assertThrows(IllegalArgumentException.class,
                   () -> service.resolveWorksheetTableName(vs, "Chart1"));
   }

   @Test
   void throwsWhenBindableAssemblyHasNoTableName() {
      ViewsheetService vsService = mock(ViewsheetService.class);
      Viewsheet vs = mock(Viewsheet.class);
      BindableVSAssembly chartAssembly = mock(BindableVSAssembly.class);
      when(vs.getAssembly("Chart1")).thenReturn(chartAssembly);
      when(chartAssembly.getTableName()).thenReturn(null);

      WizBrowseDataService service = new WizBrowseDataService(vsService, mock(BindableFieldsService.class));

      assertThrows(IllegalStateException.class,
                   () -> service.resolveWorksheetTableName(vs, "Chart1"));
   }

   @Test
   void throwsWhenViewsheetIsNull() {
      ViewsheetService vsService = mock(ViewsheetService.class);
      WizBrowseDataService service = new WizBrowseDataService(vsService, mock(BindableFieldsService.class));

      assertThrows(IllegalArgumentException.class,
                   () -> service.resolveWorksheetTableName(null, "Chart1"));
   }

   private WizBrowseDataService serviceListing(String... columns) throws Exception {
      BindableFieldsService fieldsService = mock(BindableFieldsService.class);
      Principal principal = mock(Principal.class);
      List<BindableField> fields = new java.util.ArrayList<>();

      for(String column : columns) {
         fields.add(new BindableField(column, null, null));
      }

      when(fieldsService.list(eq("live"), eq("Chart1"), any()))
         .thenReturn(List.of(new BindableTable("Orders", true, fields)));
      return new WizBrowseDataService(mock(ViewsheetService.class), fieldsService);
   }

   @Test
   void unknownColumnIsRefusedNamingIt() throws Exception {
      WizBrowseDataService service = serviceListing("PRODUCT_NAME", "STATE");

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> service.resolveColumn("live", "Chart1", "NO_SUCH_COL", mock(Principal.class), NO_AGGS));
      assertTrue(e.getMessage().contains("NO_SUCH_COL"), e.getMessage());
      assertTrue(e.getMessage().contains("Chart1"), e.getMessage());
      assertFalse(e.getMessage().toLowerCase().contains("geo"), e.getMessage());
   }

   @Test
   void wrongCaseColumnResolvesToTheRealSpelling() throws Exception {
      WizBrowseDataService service = serviceListing("PRODUCT_NAME", "STATE");

      assertEquals("PRODUCT_NAME",
                   service.resolveColumn("live", "Chart1", "product_name", mock(Principal.class), NO_AGGS));
      assertEquals("STATE",
                   service.resolveColumn("live", "Chart1", "STATE", mock(Principal.class), NO_AGGS));
   }

   private static final java.util.Map<String, String> NO_AGGS = java.util.Map.of();

   @Test
   void aggregateHeaderOfAChartMeasureResolvesToItsBaseColumn() throws Exception {
      WizBrowseDataService service = serviceListing("PRODUCT_NAME", "SUM_NUMBER_INSTOCK");
      java.util.Map<String, String> aggs =
         java.util.Map.of("Sum(SUM_NUMBER_INSTOCK)", "SUM_NUMBER_INSTOCK");

      assertEquals("SUM_NUMBER_INSTOCK",
                   service.resolveColumn("live", "Chart1", "Sum(SUM_NUMBER_INSTOCK)",
                                         mock(Principal.class), aggs));
      // another formula over a column the chart measures resolves to that column too
      assertEquals("SUM_NUMBER_INSTOCK",
                   service.resolveColumn("live", "Chart1", "Max(SUM_NUMBER_INSTOCK)",
                                         mock(Principal.class), aggs));
   }

   @Test
   void customMeasureAliasThatIsARefOfTheChartResolves() throws Exception {
      WizBrowseDataService service = serviceListing("PRODUCT_NAME", "TOTAL");
      java.util.Map<String, String> aggs = java.util.Map.of("Revenue (USD)", "TOTAL");

      assertEquals("TOTAL",
                   service.resolveColumn("live", "Chart1", "Revenue (USD)",
                                         mock(Principal.class), aggs));
   }

   @Test
   void aggregateShapedNameThatIsNotOnTheChartIsRefusedNamingIt() throws Exception {
      WizBrowseDataService service = serviceListing("PRODUCT_NAME", "SUM_NUMBER_INSTOCK");
      java.util.Map<String, String> aggs =
         java.util.Map.of("Sum(SUM_NUMBER_INSTOCK)", "SUM_NUMBER_INSTOCK");

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> service.resolveColumn("live", "Chart1", "Sum(NO_SUCH_COL)",
                                     mock(Principal.class), aggs));
      assertTrue(e.getMessage().contains("Sum(NO_SUCH_COL)"), e.getMessage());
      assertThrows(IllegalArgumentException.class,
         () -> service.resolveColumn("live", "Chart1", "Sum(NO_SUCH_COL)",
                                     mock(Principal.class), NO_AGGS));
   }

   @Test
   void columnCheckFailsOpenWhenTheListingIsUnavailable() throws Exception {
      BindableFieldsService fieldsService = mock(BindableFieldsService.class);
      when(fieldsService.list(any(), any(), any())).thenThrow(new IllegalStateException("boom"));
      WizBrowseDataService service =
         new WizBrowseDataService(mock(ViewsheetService.class), fieldsService);

      assertEquals("ANY",
                   service.resolveColumn("live", "Chart1", "ANY", mock(Principal.class), NO_AGGS));
   }
}
