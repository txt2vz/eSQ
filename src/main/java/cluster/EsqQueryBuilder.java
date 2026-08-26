package cluster;

import io.jenetics.BitChromosome;
import org.apache.lucene.search.BooleanClause;
import org.apache.lucene.search.BooleanQuery;
import org.apache.lucene.search.TermQuery;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class EsqQueryBuilder {

    int MAX_INTERSECT_LIST_SIZE = 5;
    int MAX_QUERY_SIZE = 3;

    private final List<TermQuery> tql;
    private final Map<String, List<TermQuery>> orderedIntersectMap;
    private final BooleanClause.Occur booleanClauseOccur;
    private final EsqQueryBuilderMethod builderMethod;


    public EsqQueryBuilder(List<TermQuery> termQueryList, Map<String, List<TermQuery>> orderedIntersectMap,
            EsqQueryBuilderMethod eSQbm) {
        this(termQueryList, orderedIntersectMap, eSQbm, 5, 3);
    }

    public EsqQueryBuilder(List<TermQuery> termQueryList, Map<String, List<TermQuery>> orderedIntersectMap,
            EsqQueryBuilderMethod eSQbm, int maxIntersectListSize, int maxQuerySize) {
        this.tql = termQueryList;
        this.booleanClauseOccur = BooleanClause.Occur.SHOULD;
        this.orderedIntersectMap = orderedIntersectMap;
        this.builderMethod = eSQbm;
        this.MAX_INTERSECT_LIST_SIZE = maxIntersectListSize;
    }

    public BooleanQuery.Builder[] getSingleWordQueries(int[] chromosome, final int k) {
        BooleanQuery.Builder[] arrayOfBuilders = new BooleanQuery.Builder[k];
        for (int i = 0; i < chromosome.length && i < k; i++) {
            final int allele = chromosome[i];
            if (allele < 0 || allele >= tql.size()) {
                continue;
            }
            arrayOfBuilders[i] = new BooleanQuery.Builder().add(tql.get(allele), booleanClauseOccur);
        }
        return arrayOfBuilders;
    }


    public BooleanQuery.Builder[] getIntersectExpandedQueries(int[] rootOnesIndicesArray, BitChromosome intersectChromosome,
                                                              final int k) {
        BooleanQuery.Builder[] arrayOfBuilders = new BooleanQuery.Builder[k];

        for (int i = 0; i < k; i++) {
            final int rootAllele = rootOnesIndicesArray[i];

            arrayOfBuilders[i] = new BooleanQuery.Builder().add(tql.get(rootAllele), booleanClauseOccur);
            if (builderMethod == EsqQueryBuilderMethod.SINGLE   ) {
                continue;
            }
            String rootWord = tql.get(rootAllele).getTerm().text();
            List<TermQuery> intersectTermQueryList = orderedIntersectMap.get(rootWord);

            Set<Integer> intersectAlleles = new HashSet<>();
            int startIndex = i * MAX_INTERSECT_LIST_SIZE;
            int wordsInQuery = 1;

            //interersectGeneome is in chunks for size MAX_INTERSECT_LIST_SIZE where each chunk specifies which words to add from the intersectTermQueryList for a specific root word
            int chunkIndex = 0;
            for (int j = startIndex; j < startIndex + MAX_INTERSECT_LIST_SIZE && j < intersectChromosome.length(); j++) {
                final int intersectAllele = intersectChromosome.booleanValue(j) ? chunkIndex : -1; ;
                if (intersectAllele >= 0 && intersectTermQueryList != null
                        && intersectAllele < intersectTermQueryList.size() && wordsInQuery < MAX_QUERY_SIZE) {

                    arrayOfBuilders[i].add(intersectTermQueryList.get(intersectAllele), booleanClauseOccur);
                    wordsInQuery++;
                }
                chunkIndex++;
            }
        }
        return arrayOfBuilders;
    }

}
