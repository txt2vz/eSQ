package cluster;

import index.IndexEnum;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Date;
import java.util.List;
import java.util.Locale;

//import org.apache.commons.io.FileUtils;

import groovy.time.TimeCategory;
import groovy.time.TimeDuration;

public final class SimpleGE3QuerySearchOrchestrator {

    //private static final boolean deleteResultsCompareAtStart = true;
    private static final int DEFAULT_RUNS_PER_INDEX = 5;
    private static final List<IndexEnum> INDEXES = 
    List.of(IndexEnum.NG5, IndexEnum.R4, IndexEnum.CRISIS6);
 //    List.of(IndexEnum.NG3, IndexEnum.NG5, IndexEnum.R4, IndexEnum.R5, IndexEnum.R6, IndexEnum.CRISIS3, IndexEnum.CRISIS4, IndexEnum.NG6);

    private SimpleGE3QuerySearchOrchestrator() {
    }

    public static void main(String[] args) throws IOException {
        final Date startRun = new Date();

        int runsPerIndex = args.length == 0
                ? DEFAULT_RUNS_PER_INDEX
                : Integer.parseInt(args[0]);
        if (runsPerIndex < 1) {
            throw new IllegalArgumentException("Run count must be at least 1.");
        }

        File outputDirectory = new File("GEKeywords_JSON");

        
        if (!outputDirectory.exists() && !outputDirectory.mkdirs()) {
            throw new IOException(
                    "Could not create output directory: " + outputDirectory.getAbsolutePath());
        }
        deleteExistingJsonFiles(outputDirectory);

        for (IndexEnum index : INDEXES) {
            System.out.printf("%nRunning %s (%d runs)%n", index.name(), runsPerIndex);
            SimpleGE3QuerySearch.SearchResult best = null;

            for (int run = 1; run <= runsPerIndex; run++) {
                SimpleGE3QuerySearch.SearchResult result = SimpleGE3QuerySearch.run(index, run);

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
            double percent = best.totalDocuments() == 0
                    ? 0.0
                    : best.uniqueHits() / (double) best.totalDocuments() * 100.0;
            System.out.printf(
                    "%nBest for %s: run %d, fitness %.2f, %d unique hits (%.2f%%), %d queries%n",
                    best.index().name(),
                    best.runNumber(),
                    best.fitness(),
                    best.uniqueHits(),
                    percent,
                    best.queries().size());

            var querySet = best.toQuerySet();
            querySet.printQueryTermLists();

            File outputFile = new File(
                    outputDirectory,
                    best.index().name() + "_simple_ge_keywordSet.json");
            querySet.writeQueryTermsJson(outputFile);

        }
        final Date endJavaRun = new Date();
        TimeDuration duration = TimeCategory.minus(endJavaRun, startRun);
        System.out.println("Duration for Keyword Generation: " + duration);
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
