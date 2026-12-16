package com.xpn.xwiki.plugin.lucene;

import static com.celements.common.test.CelementsTestUtils.*;
import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.apache.lucene.analysis.standard.StandardAnalyzer;
import org.apache.lucene.document.Document;
import org.apache.lucene.document.Field;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.queryParser.ParseException;
import org.apache.lucene.search.Collector;
import org.apache.lucene.search.Filter;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.ScoreDoc;
import org.apache.lucene.search.Sort;
import org.apache.lucene.search.SortField;
import org.apache.lucene.search.TopDocsCollector;
import org.apache.lucene.search.Weight;
import org.apache.lucene.store.RAMDirectory;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.xwiki.model.reference.DocumentReference;
import org.xwiki.model.reference.EntityReference;

import com.celements.common.test.AbstractComponentTest;
import com.celements.search.lucene.ILuceneSearchService;
import com.celements.search.lucene.LuceneSearchResult;
import com.xpn.xwiki.XWikiContext;
import com.xpn.xwiki.plugin.lucene.searcherProvider.SearcherProvider;
import com.xpn.xwiki.plugin.lucene.searcherProvider.SearcherProviderManager;

public class LucenePluginSearchTest extends AbstractComponentTest {

  private RAMDirectory directory;
  private IndexSearcher searcher;
  private SearcherProviderManager searcherProviderManager;
  private SearcherProvider searcherProvider;
  private LucenePlugin plugin;
  private List<Integer> observedCollectorSizes;
  private int searchPassCount;

  @Before
  public void prepareTest() throws Exception {
    observedCollectorSizes = new ArrayList<>();
    searchPassCount = 0;
    directory = new RAMDirectory();
    IndexWriterConfig cfg = new IndexWriterConfig(LucenePlugin.VERSION,
        new StandardAnalyzer(LucenePlugin.VERSION));
    try (IndexWriter writer = new IndexWriter(directory, cfg)) {
      for (int i = 1; i <= 5; i++) {
        writer.addDocument(createDocument(i));
      }
      writer.commit();
    }
    searcher = newCountingSearcher();
    searcherProviderManager = new SearcherProviderManager();
    searcherProvider = searcherProviderManager.createSearchProvider(List.of(searcher)).connect();
    plugin = new LucenePlugin("lucene", LucenePlugin.class.getName(), getContext()) {

      @Override
      TopDocsCollector<? extends ScoreDoc> createCollector(Sort sort, int collectorSize)
          throws IOException {
        observedCollectorSizes.add(collectorSize);
        return super.createCollector(sort, collectorSize);
      }

      @Override
      public SearchResults getSearchResultsWithoutChecks(String query, String[] sortField,
          String virtualWikiNames, String languages, int maxResults, XWikiContext context)
          throws IOException, ParseException {
        Sort sort = ((sortField != null) && (sortField.length == 1)
            && sortField[0].startsWith("-"))
                ? new Sort(new SortField(sortField[0].substring(1), SortField.STRING, true))
                : null;
        try (SearcherProvider sp = searcherProvider.connect()) {
          return search(query, sort, virtualWikiNames, languages, sp, true, maxResults, context);
        }
      }

      @Override
      public int getTotalHitCount(String query, String virtualWikiNames, String languages)
          throws IOException, ParseException {
        try (SearcherProvider sp = searcherProvider.connect()) {
          return countHits(query, virtualWikiNames, languages, sp);
        }
      }
    };
  }

  private Document createDocument(int index) {
    Document doc = new Document();
    doc.add(new Field(IndexFields.DOCUMENT_TYPE, LucenePlugin.DOCTYPE_WIKIPAGE,
        Field.Store.YES, Field.Index.NOT_ANALYZED));
    doc.add(new Field(IndexFields.DOCUMENT_NAME, "Doc" + index,
        Field.Store.YES, Field.Index.NOT_ANALYZED));
    doc.add(new Field(IndexFields.DOCUMENT_SPACE, "TestSpace",
        Field.Store.YES, Field.Index.NOT_ANALYZED));
    doc.add(new Field(IndexFields.DOCUMENT_WEB, "TestSpace",
        Field.Store.YES, Field.Index.NOT_ANALYZED));
    doc.add(new Field(IndexFields.DOCUMENT_WIKI, "xwiki",
        Field.Store.YES, Field.Index.NOT_ANALYZED));
    doc.add(new Field(IndexFields.DOCUMENT_FULLNAME, "TestSpace.Doc" + index,
        Field.Store.YES, Field.Index.NOT_ANALYZED));
    doc.add(new Field(IndexFields.DOCUMENT_TITLE, "hello world " + index,
        Field.Store.YES, Field.Index.ANALYZED));
    return doc;
  }

  private IndexSearcher newCountingSearcher() throws IOException {
    return new IndexSearcher(directory, true) {

      @Override
      public void search(Weight weight, Filter filter, Collector collector) throws IOException {
        searchPassCount++;
        super.search(weight, filter, collector);
      }
    };
  }

  @After
  public void tearDownTest() throws Exception {
    if (searcherProvider != null) {
      searcherProvider.disconnect();
      searcherProvider.markToClose();
    }
    if (directory != null) {
      directory.close();
    }
  }

  @Test
  public void test_countHits_matchingAndNonMatching() throws Exception {
    expect(getWikiMock().Param(eq(LucenePlugin.PROP_ANALYZER), anyObject(String.class)))
        .andReturn(StandardAnalyzer.class.getName()).anyTimes();

    replayDefault();
    assertEquals(5, plugin.countHits("hello", null, null, searcherProvider));
    assertEquals(0, plugin.countHits("nonexistent", null, null, searcherProvider));
    verifyDefault();
    assertTrue(observedCollectorSizes.isEmpty());
    assertEquals(2, searchPassCount);
    assertFalse(searcherProvider.hasSearchResultsForCurrentThread());
    searcherProvider.disconnect();
    searcherProvider.markToClose();
    assertTrue(searcherProvider.isIdle());
    assertTrue(searcherProvider.isClosed());
  }

  @Test
  public void test_search_boundedCountThenPage_consistentAcrossCommit() throws Exception {
    searcherProvider.disconnect();
    SearcherProvider initialProvider = searcherProvider;
    ILuceneSearchService searchService = getBeanFactory().getBean(ILuceneSearchService.class);

    expect(getWikiMock().getPlugin(eq("lucene"), same(getContext()))).andReturn(plugin).anyTimes();
    expect(getWikiMock().Param(eq(LucenePlugin.PROP_ANALYZER), anyObject(String.class)))
        .andReturn(StandardAnalyzer.class.getName()).anyTimes();
    expect(getWikiMock().Param(eq(LucenePlugin.PROP_RESULT_LIMIT_WITHOUT_CHECKS),
        anyObject(String.class))).andReturn("300000").anyTimes();

    replayDefault();
    LuceneSearchResult result = searchService.searchWithoutChecks("hello",
        List.of("-" + IndexFields.DOCUMENT_NAME), null).setOffset(0).setLimit(2);
    int totalCount = result.getSize();

    IndexWriterConfig cfg = new IndexWriterConfig(LucenePlugin.VERSION,
        new StandardAnalyzer(LucenePlugin.VERSION));
    try (IndexWriter writer = new IndexWriter(directory, cfg)) {
      writer.addDocument(createDocument(6));
      writer.commit();
    }
    searcherProvider = searcherProviderManager.createSearchProvider(List.of(newCountingSearcher()));
    initialProvider.markToClose();
    assertFalse("initial provider should remain open until page is read",
        initialProvider.isClosed());

    List<EntityReference> page = result.getResults();
    verifyDefault();

    assertEquals(5, totalCount);
    assertEquals(5, result.getSize());
    assertEquals(List.of(
        new DocumentReference("xwiki", "TestSpace", "Doc5"),
        new DocumentReference("xwiki", "TestSpace", "Doc4")), page);
    assertEquals(List.of(2), observedCollectorSizes);
    assertEquals(1, searchPassCount);
    assertTrue("initial provider should close after page is read", initialProvider.isClosed());
  }

  @Test
  public void test_search_boundedMaxResults_preservesTotalHits() throws Exception {
    expect(getWikiMock().Param(eq(LucenePlugin.PROP_ANALYZER), anyObject(String.class)))
        .andReturn(StandardAnalyzer.class.getName()).anyTimes();
    expect(getWikiMock().Param(eq(LucenePlugin.PROP_RESULT_LIMIT_WITHOUT_CHECKS),
        anyObject(String.class))).andReturn("300000").anyTimes();

    replayDefault();
    SearchResults results = plugin.search("hello", (Sort) null, null, null, searcherProvider,
        true, 2, getContext());
    List<SearchResult> page = results.getResults(1, 2);
    verifyDefault();

    assertEquals(5, results.getTotalHitcount());
    assertEquals(2, page.size());
    assertEquals(List.of(2), observedCollectorSizes);
    assertEquals(1, searchPassCount);
  }

  @Test
  public void test_search_preCount_zeroHits() throws Exception {
    expect(getWikiMock().Param(eq(LucenePlugin.PROP_ANALYZER), anyObject(String.class)))
        .andReturn(StandardAnalyzer.class.getName()).anyTimes();
    expect(getWikiMock().Param(eq(LucenePlugin.PROP_RESULT_LIMIT_WITHOUT_CHECKS),
        anyObject(String.class))).andReturn("300000").anyTimes();

    replayDefault();
    SearchResults results = plugin.search("nonexistent", (Sort) null, null, null, searcherProvider,
        true, -1, getContext());
    List<SearchResult> items = results.getResults();
    verifyDefault();

    assertEquals(0, results.getTotalHitcount());
    assertTrue(items.isEmpty());
    assertEquals(List.of(1), observedCollectorSizes);
    assertEquals(1, searchPassCount);
  }

  @Test
  public void test_search_preCount_fewHits_withSort() throws Exception {
    expect(getWikiMock().Param(eq(LucenePlugin.PROP_ANALYZER), anyObject(String.class)))
        .andReturn(StandardAnalyzer.class.getName()).anyTimes();
    expect(getWikiMock().Param(eq(LucenePlugin.PROP_RESULT_LIMIT_WITHOUT_CHECKS),
        anyObject(String.class))).andReturn("300000").anyTimes();

    replayDefault();
    Sort sort = new Sort(new SortField(IndexFields.DOCUMENT_NAME, SortField.STRING, true));
    SearchResults results = plugin.search("hello", sort, null, null, searcherProvider,
        true, -1, getContext());
    List<SearchResult> items = results.getResults();
    verifyDefault();

    assertEquals(5, results.getTotalHitcount());
    assertEquals(5, items.size());
    assertEquals("Doc5", items.get(0).getName());
    assertEquals("Doc1", items.get(4).getName());
    assertEquals(List.of(5), observedCollectorSizes);
    assertEquals(2, searchPassCount);
  }

}
