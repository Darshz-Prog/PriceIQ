package com.PriceIQ.PriceIQ.specification;

import com.PriceIQ.PriceIQ.entity.Product;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.springframework.data.jpa.domain.Specification;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;


public class ProductSpecification {

    public static Specification<Product> hasCategory(String category) {
        return (root, query, cb) ->
                category == null || category.isBlank()
                        ? null
                        : cb.equal(
                                cb.lower(root.get("category")),
                                category.toLowerCase()
                        );
    }

    public static Specification<Product> hasBrand(String brand) {
        return (root, query, cb) ->
                brand == null || brand.isBlank()
                        ? null
                        : cb.equal(
                                cb.lower(root.get("brand")),
                                brand.toLowerCase()
                        );
    }

    public static Specification<Product> hasBrands(List<String> brands) {
        return (root, query, cb) -> {
            if (brands == null || brands.isEmpty()) {
                return null;
            }
            List<String> lowered = brands.stream()
                    .filter(brand -> brand != null && !brand.isBlank())
                    .map(String::toLowerCase)
                    .distinct()
                    .toList();
            return lowered.isEmpty() ? null : cb.lower(root.get("brand")).in(lowered);
        };
    }

    public static Specification<Product> inStock(Boolean inStock) {
        return (root, query, cb) ->
                Boolean.TRUE.equals(inStock)
                        ? cb.greaterThan(root.get("stockQuantity"), 0)
                        : null;
    }

    /**
     * Matches name, brand, and category only. Description is intentionally excluded so a
     * product that merely mentions a keyword in its copy is not returned as a match.
     *
     * <p>Every whitespace-separated term must match, and a simple plural is also tried
     * without its trailing "s" so "Headsets" finds "Wireless Headset".</p>
     */
    public static Specification<Product> searchAny(List<String> terms) {
        return (root, query, cb) -> {
            if (terms == null || terms.isEmpty()) {
                return null;
            }

            Set<String> normalized = new LinkedHashSet<>();
            terms.stream()
                    .filter(term -> term != null && !term.isBlank())
                    .map(term -> term.toLowerCase().trim())
                    .forEach(normalized::add);

            if (normalized.isEmpty()) {
                return null;
            }

            Predicate everyTerm = cb.conjunction();
            for (String term : normalized) {
                List<Predicate> variants = new ArrayList<>();
                addTermMatches(root, cb, term, variants);
                if (term.length() > 3 && term.endsWith("s")) {
                    addTermMatches(root, cb, term.substring(0, term.length() - 1), variants);
                }
                everyTerm = cb.and(everyTerm, cb.or(variants.toArray(new Predicate[0])));
            }
            return everyTerm;
        };
    }

    private static void addTermMatches(
            Root<Product> root,
            CriteriaBuilder cb,
            String term,
            List<Predicate> matches) {
        String like = "%" + term + "%";
        matches.add(cb.like(cb.lower(root.get("name")), like));
        matches.add(cb.like(cb.lower(root.get("brand")), like));
        matches.add(cb.like(cb.lower(root.get("category")), like));
    }

    public static Specification<Product> priceGreaterThanOrEqualTo(Double minPrice) {
        return (root, query, cb) ->
                minPrice == null
                        ? null
                        : cb.greaterThanOrEqualTo(
                                root.get("currentPrice"),
                                minPrice
                        );
    }

    public static Specification<Product> priceLessThanOrEqualTo(Double maxPrice) {
        return (root, query, cb) ->
                maxPrice == null
                        ? null
                        : cb.lessThanOrEqualTo(
                                root.get("currentPrice"),
                                maxPrice
                        );
    }
}
