package com.debuggeandoideas.erp_lite;

import com.debuggeandoideas.erp_lite.persistence.jpa.repositories.ProductRepository;
import com.debuggeandoideas.erp_lite.persistence.mongo.repositories.CatalogRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

@Component
public class CatalogStartupLogger implements CommandLineRunner {

	private static final Logger log = LoggerFactory.getLogger(CatalogStartupLogger.class);

	private final CatalogRepository catalogRepository;
	private final ProductRepository productRepository;

	public CatalogStartupLogger(CatalogRepository catalogRepository, ProductRepository productRepository) {
		this.catalogRepository = catalogRepository;
		this.productRepository = productRepository;
	}

	@Override
	public void run(String... args) {
		log.info("=== MongoRepository (catalogs) ===");
		catalogRepository.findAll().forEach(catalog ->
				log.info("{} | {} | {} items", catalog.getId(), catalog.getName(), catalog.getItems().size()));

		log.info("=== JpaRepository (products) ===");
		productRepository.findAll().forEach(product ->
				log.info("{} | {} | {}", product.getId(), product.getSku(), product.getName()));
	}
}