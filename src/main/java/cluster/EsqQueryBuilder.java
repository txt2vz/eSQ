package cluster;

import io.jenetics.BitChromosome;
import org.apache.lucene.search.BooleanClause;
import org.apache.lucene.search.BooleanQuery;
import org.apache.lucene.search.TermQuery;

import cluster.ESQMain.BooleanQuerysResult;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class EsqQueryBuilder {

    int MAX_INTERSECT_LIST_SIZE = 2;

    private final List<TermQuery> tql;
    private final Map<String, List<TermQuery>> orderedIntersectMap;
    private final BooleanClause.Occur booleanClauseOccur;
    private final EsqQueryBuilderMethod builderMethod;

    public EsqQueryBuilder(List<TermQuery> termQueryList, Map<String, List<TermQuery>> orderedIntersectMap,
            EsqQueryBuilderMethod eSQbm) {
        this(termQueryList, orderedIntersectMap, eSQbm, 2);
    }

    public EsqQueryBuilder(List<TermQuery> termQueryList, Map<String, List<TermQuery>> orderedIntersectMap,
            EsqQueryBuilderMethod eSQbm, int maxIntersectListSize) {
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


    public BooleanQuery.Builder[] getIntersectQueriesList(List<Integer> rootChromosome, List<Integer> intersectChromosome,
            final int k) {
        BooleanQuery.Builder[] arrayOfBuilders = new BooleanQuery.Builder[k];
      
        for (int i = 0; i < rootChromosome.size(); i++) {
            final int rootAllele = rootChromosome.get(i);

            arrayOfBuilders[i] = new BooleanQuery.Builder().add(tql.get(rootAllele), booleanClauseOccur);
            if (builderMethod == EsqQueryBuilderMethod.SINGLE   ) {
                continue;
            }
            String rootWord = tql.get(rootAllele).getTerm().text();
            List<TermQuery> intersectTermQueryList = orderedIntersectMap.get(rootWord);

            Set<Integer> intersectAlleles = new HashSet<>();
            int startIndex = i * MAX_INTERSECT_LIST_SIZE;

            for (int j = startIndex; j < intersectChromosome.size()  && j < i + MAX_INTERSECT_LIST_SIZE; j++) {
                final int intersectAllele = intersectChromosome.get(j);
                if (intersectAllele >= 0 && intersectTermQueryList != null && intersectAlleles.add(intersectAllele)
                        && intersectAllele < intersectTermQueryList.size()) {
                    arrayOfBuilders[i].add(intersectTermQueryList.get(intersectAllele), booleanClauseOccur);
                }
            }
        }
        return arrayOfBuilders;
    }






    public BooleanQuery.Builder[] getIntersectQueries(int[] rootChromosome, int[] intersectChromosome, final int k) {
        BooleanQuery.Builder[] arrayOfBuilders = new BooleanQuery.Builder[k];

        for (int i = 0; i < k; i++) {
            final int rootAllele = rootChromosome[i];
            if (rootAllele < 0 || rootAllele >= tql.size()) {
                continue;
            }

            arrayOfBuilders[i] = new BooleanQuery.Builder().add(tql.get(rootAllele), booleanClauseOccur);
            if (builderMethod == EsqQueryBuilderMethod.SINGLE) {
                continue;
            }

            String rootWord = tql.get(rootAllele).getTerm().text();
            List<TermQuery> intersectTermQueryList = orderedIntersectMap.get(rootWord);

            Set<Integer> intersectAlleles = new HashSet<>();
            int startIndex = i * MAX_INTERSECT_LIST_SIZE;
            for (int j = startIndex; j < intersectChromosome.length; j++) {
                final int intersectAllele = intersectChromosome[j];
                if (intersectAllele >= 0 && intersectTermQueryList != null && intersectAlleles.add(intersectAllele)
                        && intersectAllele < intersectTermQueryList.size()) {
                    arrayOfBuilders[i].add(intersectTermQueryList.get(intersectAllele), booleanClauseOccur);
                }
            }
        }
        return arrayOfBuilders;
    }

    public BooleanQuery.Builder[] getIntersectQueriesN(List<Integer> rootChromosome, int[] intersectChromosome,
            final int k) {
        int[] decodedRootChromosome = new int[Math.min(rootChromosome.size(), k)];
        for (int i = 0; i < decodedRootChromosome.length; i++) {
            decodedRootChromosome[i] = rootChromosome.get(i);
        }
        return getIntersectQueries(decodedRootChromosome, intersectChromosome, k);
    }

    public BooleanQuery.Builder[] getIntersectQueriesN(BitChromosome rootChromosome, BitChromosome intersectChromosome,
            final int k) {
        List<Integer> rootIndices = new ArrayList<>();
        for (int i = 0; i < rootChromosome.length(); i++) {
            if (rootChromosome.booleanValue(i)) {
                rootIndices.add(i);
            }
        }

        int[] decodedRootChromosome = new int[Math.min(rootIndices.size(), k)];
        for (int i = 0; i < decodedRootChromosome.length; i++) {
            decodedRootChromosome[i] = rootIndices.get(i);
        }

        int[] decodedIntersectChromosome = new int[Math.min(intersectChromosome.length(), k * MAX_INTERSECT_LIST_SIZE)];
        for (int i = 0; i < decodedIntersectChromosome.length; i++) {
            decodedIntersectChromosome[i] = intersectChromosome.booleanValue(i) ? 1 : 0;
        }

        return getIntersectQueries(decodedRootChromosome, decodedIntersectChromosome, Math.min(decodedRootChromosome.length, k));
    }
}
