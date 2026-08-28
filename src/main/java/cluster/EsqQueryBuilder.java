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

    final int MAX_INTERSECT_LIST_SIZE ;
    final int MAX_QUERY_SIZE;

    private final List<TermQuery> tql;
    private final Map<String, List<TermQuery>> orderedIntersectMap;
    private final BooleanClause.Occur booleanClauseOccur = BooleanClause.Occur.SHOULD;
    private final EsqQueryBuilderMethod builderMethod;


//    public EsqQueryBuilder(List<TermQuery> termQueryList, Map<String, List<TermQuery>> orderedIntersectMap,
//            EsqQueryBuilderMethod eSQbm,) {
//        this(termQueryList, orderedIntersectMap, eSQbm, 5, 3);
//    }

    public EsqQueryBuilder(List<TermQuery> termQueryList, Map<String, List<TermQuery>> orderedIntersectMap,
            EsqQueryBuilderMethod eSQbm, int maxIntersectListSize, int maxQuerySize) {
        this.tql = termQueryList;
      //  this.booleanClauseOccur = BooleanClause.Occur.SHOULD;
        this.orderedIntersectMap = orderedIntersectMap;
        this.builderMethod = eSQbm;
        this.MAX_INTERSECT_LIST_SIZE = maxIntersectListSize;
        this.MAX_QUERY_SIZE = maxQuerySize;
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

        //just search for the first k root words, ignore others
        for (int i = 0; i < k; i++) {
            final int rootAllele = rootOnesIndicesArray[i];

            arrayOfBuilders[i] = new BooleanQuery.Builder().add(tql.get(rootAllele), booleanClauseOccur);

            //do not add additional query words for SINGLE
            if (builderMethod == EsqQueryBuilderMethod.SINGLE   ) {
                continue;
            }
            String rootWord = tql.get(rootAllele).getTerm().text();
            List<TermQuery> intersectTermQueryList = orderedIntersectMap.get(rootWord);

     //       Set<Integer> intersectAlleles = new HashSet<>();

            //once we have the rootWord we use the intersectChromosome to determine if an intersecting word is to be added or not
            //the chromosome is divided into chunks of size MAX_INTERSECT_LIST_SIZE.  We only use the first k chunks - the rest of the chromosome is discarded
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
