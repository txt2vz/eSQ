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
import io.jenetics.util.IntRange;

import org.apache.lucene.search.BooleanQuery;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.apache.commons.io.FileUtils;



public class ESQMain {

    static final double K_PENALTY = 0.04d;
    static EsqQueryBuilder esqQueryBuilder;
    static EsqQueryBuilderMethod eSqQueryBuilderMethod = EsqQueryBuilderMethod.INTERSECT;

    final static int popSize = 400;
    final static int maxGen = 1500;
    final static int maxWordListValue = 80;
    final static int maxK = 8;
    final static int minK = 2;
    final static int maxIntersectListSize = 2;
    final static int numberOfJobs = 2;
    final static int numberMaxFitJobs = 5;
    final static boolean expandKeywordClustersWithPython = true;

    static List<IndexEnum> indexList = Arrays.asList(
           
            IndexEnum.NG5,
            IndexEnum.CRISIS6,
            IndexEnum.R4

    // IndexEnum.CRISIS3,
    // IndexEnum.CRISIS4,
    // IndexEnum.NG3,
    // IndexEnum.NG6,
    // IndexEnum.R5,
    // IndexEnum.R6
    );
    
    record BooleanQuerysResult(
                    int k,
                    List<Integer> decodedRootChromosome, 
                    List<Integer> decodedIntersectChromosome) {}

    static BooleanQuerysResult getBooleanQueryIndicesFromGenotype(final Genotype<BitGene> gt) {

        BitChromosome rootChromosome = (BitChromosome) gt.get(0);
        BitChromosome intersectChromosome = (BitChromosome) gt.get(1);

        final int bitCount =  rootChromosome.bitCount();// < maxK ? rootChromosome.bitCount() : maxK;
        final int k = bitCount > maxK ? maxK : bitCount;

        List<Integer> rootIndices = new ArrayList<>();
        int wordCount=0;
        for (int i = 0; i < rootChromosome.length(); i++) {
            if (wordCount< maxK && rootChromosome.booleanValue(i)) {
                rootIndices.add(i);
                wordCount++;
            }
        }

        List<Integer> intersectIndices = new ArrayList<>();
        int clusterIndex = 0;
        for (int i = 0; i < intersectChromosome.length() && i < (k * maxIntersectListSize); i++) {
            if (intersectChromosome.booleanValue(i)) {
                intersectIndices.add(i % (maxIntersectListSize + 1)   );
            }
        }

        return new BooleanQuerysResult(k, rootIndices, intersectIndices);
    }
     

    static double searchQueryFitness(final Genotype<BitGene> gt) {

        BooleanQuerysResult querysResult = getBooleanQueryIndicesFromGenotype(gt);
        
        if (querysResult.k < minK) {
            return Double.NEGATIVE_INFINITY;
        }   
        if (querysResult.decodedRootChromosome == null) {
            return Double.NEGATIVE_INFINITY;
        }
               
        final int overCount  = querysResult.k > maxK ? querysResult.k - maxK : 0;

        if (overCount > maxK){//  (maxK * 1.1)) {
            return 0.0d;
        }

        BooleanQuery.Builder[] bqbArray = esqQueryBuilder.getIntersectQueriesList(querysResult.decodedRootChromosome, querysResult.decodedIntersectChromosome, querysResult.k);
        QuerySet querySet = new QuerySet(bqbArray);
        final int uniqueHits = querySet.getTotalHitsReturnedByOnlyOneQuery();
        return uniqueHits * (1.0 - (K_PENALTY * querysResult.k)) ;// - overCount;
    }

    public static void main(String[] args) throws Exception {

        final Date startRun = new Date();

        File keywordDir = new File("Keywords_JSON");
        try {
            // delete existing keyword directory and contents if it exists to avoid
            // confusion with old results
            FileUtils.deleteDirectory(keywordDir);
            System.out.println("Keyword directory deleted successfully!");
            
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
                            eSqQueryBuilderMethod, maxIntersectListSize);

                    final Factory<Genotype<BitGene>> gtf = Genotype.of(
                            BitChromosome.of(maxWordListValue, rootChromosomeProbability),  //(double) maxK / ((double) maxWordListValue * 2)),
                            BitChromosome.of(maxK * maxIntersectListSize, 0.5));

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
                                        BooleanQuerysResult querysResult = getBooleanQueryIndicesFromGenotype(g);
                                        BooleanQuery.Builder[] arrayOfQueryBuilders = esqQueryBuilder.getIntersectQueriesList(querysResult.decodedRootChromosome, querysResult.decodedIntersectChromosome, querysResult.k);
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

                    BooleanQuerysResult querysResult = getBooleanQueryIndicesFromGenotype(genotype);          
                    BooleanQuery.Builder[] arrayOfQueryBuilders = esqQueryBuilder.getIntersectQueriesList(querysResult.decodedRootChromosome, querysResult.decodedIntersectChromosome, querysResult.k);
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