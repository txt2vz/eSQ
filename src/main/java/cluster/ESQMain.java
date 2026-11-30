package cluster;

import groovy.time.TimeCategory;
import groovy.time.TimeDuration;
import index.IndexEnum;
import index.Indexes;
import io.jenetics.*;
import io.jenetics.engine.Engine;
import io.jenetics.engine.EvolutionStatistics;
import io.jenetics.util.Factory;

import static io.jenetics.engine.EvolutionResult.toBestPhenotype;

import org.apache.lucene.search.BooleanQuery;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;

import org.apache.commons.io.FileUtils;



public class ESQMain {

    static final double K_PENALTY = 0.03d;
    static EsqQueryBuilder esqQueryBuilder;
    static EsqQueryBuilderMethod eSqQueryBuilderMethod = EsqQueryBuilderMethod.INTERSECT;

    final static int popSize = 200;
    final static int maxGen = 1200;
    final static int maxWordListValue = 80;
    final static int maxK = 8;
    final static int minK = 2;
    final static int maxIntersectListSize = 3;
    final static int maxQuerySize = 3;
    final static int numberOfJobs = 2;
    final static int numberMaxFitJobs = 5;
    final static boolean expandKeywordClustersWithPython = true;
    static boolean deleteResultsCompareAtStart = true;

    static List<IndexEnum> indexList = Arrays.asList(
           
            IndexEnum.NG5,
            IndexEnum.CRISIS6,
            IndexEnum.R4,

    IndexEnum.CRISIS3,
    IndexEnum.CRISIS4,
    IndexEnum.NG3,
    IndexEnum.NG6,
    IndexEnum.R5,
    IndexEnum.R6
    );
    
    record BooleanQuerysResult(
                    int k,
                    int[] rootOnesIndicesArray,
                    BitChromosome intersectChromosome) {}


    static BooleanQuerysResult decodeRootIndicesFromGenotype(final Genotype<BitGene> gt) {

        BitChromosome kChromosome = (BitChromosome) gt.get(0);
        BitChromosome rootChromosome = (BitChromosome) gt.get(1);
        BitChromosome intersectChromosome = (BitChromosome) gt.get(2);

        final int bitCount =  kChromosome.bitCount();
        final int k = bitCount + 2;
        assert k >= 2 && k <= 8;
                //bitCount > maxK ? maxK : bitCount;

        int[] rootOnesIndicesArray = rootChromosome.ones().toArray();
        return new BooleanQuerysResult(k, rootOnesIndicesArray, intersectChromosome);
    }
     

    static double searchQueryFitness(final Genotype<BitGene> gt) {

        BooleanQuerysResult querysResult = decodeRootIndicesFromGenotype(gt);

        if (querysResult.rootOnesIndicesArray.length < querysResult.k) {
            return Double.NEGATIVE_INFINITY;
        }
               
       // final int overCount  = querysResult.rootOnesIndicesArray.length > maxK ? querysResult.rootOnesIndicesArray.length - maxK : 0;

      //  if (overCount > maxK){//  (maxK * 1.1)) {
      //      return 0.0d;
       // }

        BooleanQuery.Builder[] bqbArray = esqQueryBuilder.getIntersectExpandedQueries(querysResult.rootOnesIndicesArray, querysResult.intersectChromosome, querysResult.k);
        QuerySet querySet = new QuerySet(bqbArray);
        final int uniqueHits = querySet.getTotalHitsReturnedByOnlyOneQuery();
        return uniqueHits * (1.0 - (K_PENALTY * querysResult.k)) ;// - overCount;
  //     double compactness = uniqueHits * uniqueHits / (double) (querySet.getTotalHitsAllQueries() + 1);
   //     double overlapPenalty = Math.max(0, querySet.getTotalHitsAllQueries() - uniqueHits);
   //     return compactness - 0.05 * overlapPenalty - 0.03 * querysResult.k;
    }

    public static void main(String[] args) throws Exception {

        final Date startRun = new Date();

        File keywordDir = new File("Keywords_JSON");
        try {
            // delete existing keyword directory and contents if it exists to avoid
            // confusion with old results
            FileUtils.deleteDirectory(keywordDir);
            System.out.println("Keyword directory deleted successfully!");

            if (deleteResultsCompareAtStart) {
                File resultsFile = new File("results/results_compare.csv");
                FileUtils.delete(resultsFile);
                System.out.println("Results compare file deleted successfully!");
            }
            
        } catch (IOException e) {
            System.out.println("Failed to delete keyword directory: " + e.getMessage());
        }

        final double rootChromosomeProbability = (double) maxK / (double) (maxWordListValue * 2) ;

        for (IndexEnum index : indexList) {
            Indexes.setIndex(index);
            Indexes.setImportantTermQueryList(maxWordListValue);

            List<Phenotype<BitGene, Double>> jeneticsResultList = new ArrayList<>();

            IntStream.range(0, numberOfJobs).forEach(jobNumber -> {

                double[] bestJobFitness = { Double.NEGATIVE_INFINITY };
                QuerySet[] bestJobQuerySet = new QuerySet[1];

                IntStream.range(0, numberMaxFitJobs).forEach(maxFitjob -> {               

                    esqQueryBuilder = new EsqQueryBuilder(Indexes.termQueryList, Indexes.orderedIntersectMap,
                            eSqQueryBuilderMethod, maxIntersectListSize, maxQuerySize);

                    final Factory<Genotype<BitGene>> gtf = Genotype.of(
                            BitChromosome.of((maxK -2), 0.5),
                            BitChromosome.of(maxWordListValue, rootChromosomeProbability),
                            BitChromosome.of((maxK -2) * maxIntersectListSize, 0.5));

                    final Engine<BitGene, Double> engine = Engine
                            .builder(
                                    ESQMain::searchQueryFitness, gtf)
                            .populationSize(popSize)
                            .selector(new TournamentSelector<>(3))
                            .alterers(                                   
                                    new SinglePointCrossover<>(0.3),
                                    new Mutator<>(0.1))
                            .build();

                    final EvolutionStatistics<Double, ?> statistics = EvolutionStatistics.ofNumber();
                    AtomicReference<Double> fitness = new AtomicReference<>((double) 0);

                    final Phenotype<BitGene, Double> jeneticsResult =

                            engine.stream()
                                    .limit(maxGen)
                                    .peek(ind -> {
                                        Genotype<BitGene> g = ind.bestPhenotype().genotype();
                                        fitness.set(ind.bestPhenotype().fitness());
                                        BooleanQuerysResult querysResult = decodeRootIndicesFromGenotype(g);
                                        BooleanQuery.Builder[] arrayOfQueryBuilders = esqQueryBuilder.getIntersectExpandedQueries(querysResult.rootOnesIndicesArray, querysResult.intersectChromosome, querysResult.k);
                                        final int kForBestIndividual = arrayOfQueryBuilders == null ? 0 : arrayOfQueryBuilders.length;

                                        if (ind.generation() % 100 == 0) {
                                            System.out.println("Gen: " + ind.generation() + " Index: " + index.name()
                                                    + " bestPhenoFit: " + ind.bestFitness() + " k: " + kForBestIndividual);
                                        }
                                    })
                                    .peek(statistics)
                                    .collect(toBestPhenotype());

                    jeneticsResultList.add(jeneticsResult);
                    Genotype<BitGene> genotype = jeneticsResult.genotype();      

                    BooleanQuerysResult querysResult = decodeRootIndicesFromGenotype(genotype);
                    BooleanQuery.Builder[] arrayOfQueryBuilders = esqQueryBuilder.getIntersectExpandedQueries(querysResult.rootOnesIndicesArray, querysResult.intersectChromosome, querysResult.k);
                    QuerySet querySet = new QuerySet(arrayOfQueryBuilders);
                    querySet.printQueryMap();

                    if (jeneticsResult.fitness() > bestJobFitness[0]) {
                        bestJobFitness[0] = jeneticsResult.fitness();
                        bestJobQuerySet[0] = querySet;
                    }

                    System.out.println("Gen: " + jeneticsResult.generation() + " Fitness: " + jeneticsResult.fitness() );
                    System.out.println("*********************************************************** \n");
                });

                System.out.println("Best fitness for jobNumber " + jobNumber + ": " + bestJobFitness[0]);
                if (bestJobQuerySet[0] != null) {
                    bestJobQuerySet[0].printQueryMap();
                    bestJobQuerySet[0].printQueryTermLists();

                    if (!keywordDir.exists()) {
                        keywordDir.mkdirs();
                    }
                    File keywordFile = new File(keywordDir, index.name() + "_keywordSet_" + jobNumber + ".json");
                    bestJobQuerySet[0].writeQueryTermsJson(keywordFile);

                    System.out.println("Best query keyword sets written to " + keywordFile.getAbsolutePath());
                } else {
                    System.out.println("No best query map was selected for jobNumber " + jobNumber);
                }
            });
        }

        final Date endJavaRun = new Date();
        TimeDuration duration = TimeCategory.minus(endJavaRun, startRun);
        System.out.println("Duration for Keyword Generation: " + duration);

        if (expandKeywordClustersWithPython) {
            int pythonExitCode = CallPythonToExpandKeywordClusters.processPythonExpandClusters();
            if (pythonExitCode == 0) {
                System.out.println("Python expansion of keyword clusters completed successfully.");
                final Date endTotalRun = new Date();
                TimeDuration totalDuration = TimeCategory.minus(endTotalRun, startRun);
                System.out.println("Total Duration for Keyword Generation and Expansion: " + totalDuration);
            } else {
                System.out.println("Python expansion of keyword clusters did not complete successfully.");
            }
        }
    }
}