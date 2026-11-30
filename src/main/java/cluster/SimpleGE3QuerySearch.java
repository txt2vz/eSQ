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

    public static void main(String[] args) throws IOException {
        Indexes.setIndex(IndexEnum.R4);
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
        Phenotype<IntegerGene, Double> best = engine.stream()
                .limit(MAX_GENERATIONS)
                .peek(statistics)
                .peek(result -> {
                    if (result.generation() % 2 == 0) {
                        List<List<TermQuery>> bestQueries = decode(
                                result.bestPhenotype().genotype(),
                                Indexes.termQueryList,
                                Indexes.orderedIntersectMap);
                        int bestUniqueHits = countUniqueHits(toQueries(bestQueries));
                        double percentOfDocuments = bestUniqueHits / (double) totalDocuments * 100.0;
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
        QuerySet querySet = new QuerySet(toQueries(bestQueries));

        System.out.println("Best fitness (documents matched by exactly one query): " + best.fitness());
        System.out.println("Best unique hits: " + countUniqueHits(toQueries(bestQueries)));
        System.out.println("Best cluster count: " + bestQueries.size());
        querySet.printQueryTermLists();
       // System.out.println(statistics);

        File outputDirectory = new File("Keywords_JSON");
        if (!outputDirectory.exists() && !outputDirectory.mkdirs()) {
            throw new IOException("Could not create output directory: " + outputDirectory.getAbsolutePath());
        }
        File outputFile = new File(
                outputDirectory,
                Indexes.index.name() + "_simple_ge_keywordSet.json");
        querySet.writeQueryTermsJson(outputFile);
        System.out.println("Keyword queries written to " + outputFile.getAbsolutePath());
    }
}
