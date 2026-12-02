package com.source.open.repository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;

import com.source.open.entity.InstanceNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies the (ipAddress, port) unique constraint added this session
 * actually rejects a duplicate pair at the database level - the application
 * layer (NetworkController.addNode) already checks for one first, but that
 * check alone leaves a race between two concurrent requests.
 */
@DataJpaTest
class InstanceNodeRepositoryDataJpaTest {

	@Autowired
	private InstanceNodeRepository repository;

	private InstanceNode node(String ip, int port) {
		InstanceNode node = new InstanceNode();
		node.setIpAddress(ip);
		node.setPort(port);
		return node;
	}

	@Test
	void duplicateIpAndPortIsRejected() {
		repository.saveAndFlush(node("192.168.1.5", 9005));

		assertThatThrownBy(() -> repository.saveAndFlush(node("192.168.1.5", 9005)))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void sameIpWithDifferentPortIsAllowed() {
		repository.saveAndFlush(node("192.168.1.5", 9005));
		repository.saveAndFlush(node("192.168.1.5", 9006));

		assertThat(repository.findAll()).hasSize(2);
	}
}
