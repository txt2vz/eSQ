package cluster

import io.jenetics.Genotype
import io.jenetics.Chromosome
import io.jenetics.IntegerChromosome
import io.jenetics.IntegerGene
import org.apache.lucene.index.Term
import org.apache.lucene.search.BooleanClause
import org.apache.lucene.search.BooleanQuery
import org.apache.lucene.search.TermQuery
import spock.lang.Specification

import java.util.Arrays

class EvolveClusterSearchQueryTest extends Specification {

    private static final String FIELD = "contents"

    def "decode returns clusters with one to three terms"() {
        setup:
        TermQuery root = termQuery("root")
        TermQuery related = termQuery("related")
        Genotype<IntegerGene> genotype = genotype()

        when:
        def clusters = invokeDecode(genotype, [root, related], [
                "root": [related],
                "related": [root]
        ])

        then:
        clusters.size() >= 2
        clusters.size() <= 8
        clusters.every { it.size() >= 1 && it.size() <= 3 }
        clusters.every { cluster ->
            cluster.collect { it.term.text() }.unique().size() == cluster.size()
        }
    }

    def "decode uses only the root term when no related terms exist"() {
        setup:
        TermQuery root = termQuery("root")
        Genotype<IntegerGene> genotype = genotype()

        when:
        def clusters = invokeDecode(genotype, [root], [:])

        then:
        clusters.every { it.size() == 1 }
        clusters.every { it.first().term.text() == "root" }
    }

    def "toQueries builds one should-clause per cluster term"() {
        setup:
        TermQuery first = termQuery("first")
        TermQuery second = termQuery("second")

        when:
        def builders = invokeToQueries([[first, second]])

        then:
        builders.size() == 1
        BooleanQuery query = builders.first().build()
        query.clauses().size() == 2
        query.clauses().every { it.occur() == BooleanClause.Occur.SHOULD }
    }

    private static TermQuery termQuery(String text) {
        new TermQuery(new Term(FIELD, text))
    }

    private static Genotype<IntegerGene> genotype() {
        Chromosome<IntegerGene> chromosome = IntegerChromosome.of(0, 256, 33)
        Genotype.of(Arrays.asList(chromosome))
    }

    private static List<List<TermQuery>> invokeDecode(
            Genotype<IntegerGene> genotype,
            List<TermQuery> terms,
            Map<String, List<TermQuery>> relatedTerms) {
        def method = EvolveClusterSearchQuery.getDeclaredMethod(
                "decode",
                Genotype,
                List,
                Map)
        method.accessible = true
        method.invoke(null, genotype, terms, relatedTerms)
    }

    private static BooleanQuery.Builder[] invokeToQueries(List<List<TermQuery>> clusters) {
        def method = EvolveClusterSearchQuery.getDeclaredMethod(
                "toQueries",
                List)
        method.accessible = true
        (BooleanQuery.Builder[]) method.invoke(null, clusters)
    }
}
