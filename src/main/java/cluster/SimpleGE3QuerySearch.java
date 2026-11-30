package cluster;

import index.IndexEnum;
import index.Indexes;
import io.jenetics.Genotype;
import io.jenetics.IntegerChromosome;
import io.jenetics.IntegerGene;
import io.jenetics.Mutator;
import io.jenetics.Phenotype;
import io.jenetics.SinglePointCrossover;
import io.jenetics.TournamentSelector;
import io.jenetics.engine.Engine;
import io.jenetics.engine.EvolutionStatistics;
import io.jenetics.util.Factory;
import org.apache.lucene.search.BooleanClause;
import org.apache.lucene.search.BooleanQuery;
import org.apache.lucene.search.TermQuery;
import org.apache.lucene.search.TotalHitCountCollector;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static io.jenetics.engine.EvolutionResult.toBestPhenotype;

public class SimpleGE3QuerySearch {

    private static final int MIN_CLUSTER_COUNT = 2;
    private static final int MAX_CLUSTER_COUNT = 8;
    private static final int MAX_WORDS_PER_QUERY = 3;
    private static final int MAX_WORD_LIST_SIZE = 80;
    private static final int CODON_MAX = 256;
    private static final int POPULATION_SIZE = 100;
    private static final int MAX_GENERATIONS = 200;

    private SimpleGE3QuerySearch() {}

    private static double fitness(Genotype<IntegerGene> genotype) {
        List<List<TermQuery>> queries = decode(
                genotype,
                Indexes.termQueryList,
                Indexes.orderedIntersectMap);
        int clusterCount = queries.size();
        int uniqueHits = countUniqueHits(toQueries(queries));

        return uniqueHits * (1.0 - (0.02d * clusterCount));
    }

    private static BooleanQuery.Builder[] toQueries(List<List<TermQuery>> queryTerms) {
        BooleanQuery.Builder[] queries = new BooleanQuery.Builder[queryTerms.size()];
        for (int i = 0; i < queryTerms.size(); i++) {
            BooleanQuery.Builder query = new BooleanQuery.Builder();
            for (TermQuery term : queryTerms.get(i)) {
                query.add(term, BooleanClause.Occur.SHOULD);
            }
            queries[i] = query;
        }
        return queries;
    }

    private static int countUniqueHits(BooleanQuery.Builder[] queries) {
        int uniqueHits = 0;
        for (int i = 0; i < queries.length; i++) {
            BooleanQuery.Builder exactlyOne = new BooleanQuery.Builder();
            exactlyOne.add(queries[i].build(), BooleanClause.Occur.MUST);
            for (int j = 0; j < queries.length; j++) {
                if (j != i) {
                    exactlyOne.add(queries[j].build(), BooleanClause.Occur.MUST_NOT);
                }
            }

            TotalHitCountCollector collector = new TotalHitCountCollector();
            try {
                Indexes.indexSearcher.search(exactlyOne.build(), collector);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            uniqueHits += collector.getTotalHits();
        }
        return uniqueHits;
    }

    private static List<List<TermQuery>> decode(
            Genotype<IntegerGene> genotype,
            List<TermQuery> terms,
            Map<String, List<TermQuery>> relatedTerms) {
        IntegerChromosome codons = (IntegerChromosome) genotype.get(0);
        int clusterCount = MIN_CLUSTER_COUNT
                + Math.floorMod(codons.get(0).intValue(), MAX_CLUSTER_COUNT - MIN_CLUSTER_COUNT + 1);

        List<List<TermQuery>> queries = new ArrayList<>(clusterCount);
        for (int i = 0; i < clusterCount; i++) {
            int blockStart = 1 + i * (MAX_WORDS_PER_QUERY + 1);
            int wordCount = 1 + Math.floorMod(
                    codons.get(blockStart).intValue(),
                    MAX_WORDS_PER_QUERY);
            int rootIndex = Math.floorMod(codons.get(blockStart + 1).intValue(), terms.size());
            TermQuery rootTerm = terms.get(rootIndex);
            List<TermQuery> queryTerms = new ArrayList<>(wordCount);
            Set<String> selectedTerms = new HashSet<>();
            queryTerms.add(rootTerm);
            selectedTerms.add(rootTerm.getTerm().text());

            List<TermQuery> related = relatedTerms.getOrDefault(rootTerm.getTerm().text(), List.of());
            for (int word = 1; word < wordCount && !related.isEmpty(); word++) {
                int relatedIndex = Math.floorMod(
                        codons.get(blockStart + 1 + word).intValue(),
                        related.size());
                TermQuery relatedTerm = related.get(relatedIndex);
                if (selectedTerms.add(relatedTerm.getTerm().text())) {
                    queryTerms.add(relatedTerm);
                }
            }
            queries.add(queryTerms);
        }
        return queries;
    }

    /** Runs the genetic search once on the selected index. */
    public static SearchResult run(IndexEnum index, int runNumber) throws IOException {
        // The index state is shared globally. Reuse it for repeated runs on the same
        // index, and close it before switching to another index.
        if (Indexes.index != index || Indexes.indexReader == null) {
            if (Indexes.indexReader != null) {
                Indexes.indexReader.close();
            }
            Indexes.setIndex(index);
        }
        Indexes.setImportantTermQueryList(MAX_WORD_LIST_SIZE);

        if (Indexes.termQueryList.isEmpty()) {
            throw new IllegalStateException(Indexes.index.name() + " must provide at least one candidate term.");
        }
        int totalDocuments = Indexes.indexReader.numDocs();

        Factory<Genotype<IntegerGene>> genotypeFactory = Genotype.of(
                IntegerChromosome.of(
                        0,
                        CODON_MAX,
                        1 + MAX_CLUSTER_COUNT * (MAX_WORDS_PER_QUERY + 1)));
        Engine<IntegerGene, Double> engine = Engine
                .builder(SimpleGE3QuerySearch::fitness, genotypeFactory)
                .populationSize(POPULATION_SIZE)
                .selector(new TournamentSelector<>(3))
                .alterers(
                        new SinglePointCrossover<>(0.3),
                        new Mutator<>(0.1))
                .build();

        EvolutionStatistics<Double, ?> statistics = EvolutionStatistics.ofNumber();
        System.out.printf("%n%s, run %d:%n", index.name(), runNumber);
        Phenotype<IntegerGene, Double> best = engine.stream()
                .limit(MAX_GENERATIONS)
                .peek(statistics)
                .peek(result -> {
                    if (result.generation() % 20 == 0) {
                        List<List<TermQuery>> bestQueries = decode(
                                result.bestPhenotype().genotype(),
                                Indexes.termQueryList,
                                Indexes.orderedIntersectMap);
                        int bestUniqueHits = countUniqueHits(toQueries(bestQueries));
                        double percentOfDocuments = totalDocuments == 0
                                ? 0.0
                                : bestUniqueHits / (double) totalDocuments * 100.0;
                        System.out.printf(
                                Locale.ROOT,
                                "Generation %d: best fitness %.2f; %d unique hits (%.2f%% of %d %s documents); %d clusters%n",
                                result.generation(),
                                result.bestFitness(),
                                bestUniqueHits,
                                percentOfDocuments,
                                totalDocuments,
                                Indexes.index.name(),
                                bestQueries.size());
                    }
                })
                .collect(toBestPhenotype());

        List<List<TermQuery>> bestQueries = decode(
                best.genotype(),
                Indexes.termQueryList,
                Indexes.orderedIntersectMap);
        int uniqueHits = countUniqueHits(toQueries(bestQueries));
        return new SearchResult(index, runNumber, best.fitness(), uniqueHits, totalDocuments, bestQueries);
    }

    public static void main(String[] args) throws IOException {
        SimpleGE3QuerySearchOrchestrator.main(args);
    }

    public static final class SearchResult {
        private final IndexEnum index;
        private final int runNumber;
        private final double fitness;
        private final int uniqueHits;
        private final int totalDocuments;
        private final List<List<TermQuery>> queries;

        private SearchResult(
                IndexEnum index,
                int runNumber,
                double fitness,
                int uniqueHits,
                int totalDocuments,
                List<List<TermQuery>> queries) {
            this.index = index;
            this.runNumber = runNumber;
            this.fitness = fitness;
            this.uniqueHits = uniqueHits;
            this.totalDocuments = totalDocuments;
            this.queries = queries;
        }

        public IndexEnum index() {
            return index;
        }

        public int runNumber() {
            return runNumber;
        }

        public double fitness() {
            return fitness;
        }

        public int uniqueHits() {
            return uniqueHits;
        }

        public int totalDocuments() {
            return totalDocuments;
        }

        public List<List<TermQuery>> queries() {
            return queries;
        }

        public QuerySet toQuerySet() {
            return new QuerySet(toQueries(queries));
        }
    }
}
