package cluster;

import index.IndexEnum;
import index.Indexes;

import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import groovy.time.TimeCategory;
import groovy.time.TimeDuration;

public final class ESQMain {

    private static final boolean expandKeywordClustersWithPython = true;
    private static final int DEFAULT_RUNS_PER_INDEX = 5;
    private static final List<IndexEnum> INDEXES =
            List.of(IndexEnum.CRISIS6, IndexEnum.NG5, IndexEnum.R4);
       //  List.of(IndexEnum.CRISIS3, IndexEnum.CRISIS4, IndexEnum.CRISIS6, IndexEnum.NG3, IndexEnum.NG5, IndexEnum.NG6, IndexEnum.R4, IndexEnum.R5, IndexEnum.R6);

    private static final int MAX_WORD_LIST_SIZE = 80;

    private ESQMain() {
    }

    public static void main(String[] args) throws IOException, InterruptedException {
        final Date startRun = new Date();

        int runsPerIndex = args.length == 0
                ? DEFAULT_RUNS_PER_INDEX
                : Integer.parseInt(args[0]);
        if (runsPerIndex < 1) {
            throw new IllegalArgumentException("Run count must be at least 1.");
        }

        File outputDirectory = new File("Query_Keywords_JSON");
        
        if (!outputDirectory.exists() && !outputDirectory.mkdirs()) {
            throw new IOException(
                    "Could not create output directory: " + outputDirectory.getAbsolutePath());
        }
        deleteExistingJsonFiles(outputDirectory);

        try (BufferedWriter resultsWriter = Files.newBufferedWriter(
                Path.of("results", "GAresults.csv"),
                StandardCharsets.UTF_8)) {
            resultsWriter.write("index,best_fitness,unique_hits,percent_documents_matched,total_documents,number_of_queries");
            resultsWriter.newLine();

            for (IndexEnum index : INDEXES) {
                System.out.printf("%nRunning %s (%d runs)%n", index.name(), runsPerIndex);
                EvolveClusterSearchQuery.SearchResult best = null;
                Indexes.setIndex(index);
                Indexes.setImportantTermQueryList(MAX_WORD_LIST_SIZE);

                for (int run = 1; run <= runsPerIndex; run++) {
                    EvolveClusterSearchQuery.SearchResult result = EvolveClusterSearchQuery.run(index, run);

                    System.out.printf(
                            "Run %d result: fitness %.2f; %d unique hits%n",
                            run,
                            result.fitness(),
                            result.uniqueHits());

                    if (best == null || result.fitness() > best.fitness()) {
                        best = result;
                    }
                }

                // Save before moving to the next index: QuerySet uses the shared Indexes state.
                var querySet = best.toQuerySet();
                int matchedDocuments = querySet.getTotalHitsAllQueries();            
                double percent = best.totalDocuments() == 0
                        ? 0.0
                        : best.uniqueHits() / (double) best.totalDocuments() * 100.0;
                System.out.printf(
                        "%nBest for %s: run %d, fitness %.2f, %d unique hits, %d matched documents (%.2f%%), %d queries%n",
                        best.index().name(),
                        best.runNumber(),
                        best.fitness(),
                        best.uniqueHits(),
                        matchedDocuments,
                        percent,
                        best.queries().size());

                resultsWriter.write(String.format(
                        Locale.ROOT,
                        "%s,%.2f,%d,%.2f,%d,%d",
                        best.index().name(),
                        best.fitness(),
                        best.uniqueHits(),
                        percent,
                        best.totalDocuments(),
                        best.queries().size()));
                resultsWriter.newLine();
                resultsWriter.flush();

                querySet.printQueryTermLists();

                File outputFile = new File(
                        outputDirectory,
                        best.index().name() + "__keywordSet.json");
                querySet.writeQueryTermsJson(outputFile);

            }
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

    private static void deleteExistingJsonFiles(File directory) throws IOException {
        try (var files = Files.list(directory.toPath())) {
            for (Path file : files
                    .filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".json"))
                    .toList()) {
                Files.delete(file);
            }
        }
    }
}
