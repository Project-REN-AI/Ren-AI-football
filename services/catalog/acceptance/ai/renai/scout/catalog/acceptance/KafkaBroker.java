// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.acceptance;

import com.github.dockerjava.api.command.InspectContainerResponse;
import java.io.IOException;
import org.junit.jupiter.api.Tag;
import org.testcontainers.containers.Container.ExecResult;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.Transferable;
import org.testcontainers.utility.DockerImageName;

@Tag("integration")
final class KafkaBroker extends GenericContainer<KafkaBroker> {

  private static final int PORT = 9092;
  private static final String INTERNAL = "localhost:9094";
  private static final String ADVERTISED = "/tmp/advertised-listeners";
  private static final String BIN = "/opt/kafka/bin/";

  KafkaBroker(String image) {
    super(DockerImageName.parse(image));
    withExposedPorts(PORT);
    withEnv("CLUSTER_ID", "4L6g3nShT-eMCtK--X86sw");
    withEnv("KAFKA_NODE_ID", "1");
    withEnv("KAFKA_PROCESS_ROLES", "broker,controller");
    withEnv("KAFKA_LISTENERS", "PLAINTEXT://:9092,INTERNAL://:9094,CONTROLLER://:9093");
    withEnv(
        "KAFKA_LISTENER_SECURITY_PROTOCOL_MAP",
        "CONTROLLER:PLAINTEXT,PLAINTEXT:PLAINTEXT,INTERNAL:PLAINTEXT");
    withEnv("KAFKA_CONTROLLER_LISTENER_NAMES", "CONTROLLER");
    withEnv("KAFKA_INTER_BROKER_LISTENER_NAME", "INTERNAL");
    withEnv("KAFKA_CONTROLLER_QUORUM_VOTERS", "1@localhost:9093");
    withEnv("KAFKA_OFFSETS_TOPIC_REPLICATION_FACTOR", "1");
    withEnv("KAFKA_TRANSACTION_STATE_LOG_REPLICATION_FACTOR", "1");
    withEnv("KAFKA_TRANSACTION_STATE_LOG_MIN_ISR", "1");
    withEnv("KAFKA_GROUP_INITIAL_REBALANCE_DELAY_MS", "0");
    withEnv("KAFKA_NUM_PARTITIONS", "1");
    withCommand(
        "sh",
        "-c",
        "while [ ! -f "
            + ADVERTISED
            + " ]; do sleep 0.1; done; export KAFKA_ADVERTISED_LISTENERS=$(cat "
            + ADVERTISED
            + "); exec /etc/kafka/docker/run");
    waitingFor(Wait.forLogMessage(".*Kafka Server started.*", 1));
  }

  @Override
  protected void containerIsStarting(InspectContainerResponse containerInfo) {
    copyFileToContainer(
        Transferable.of("PLAINTEXT://" + bootstrapServers() + ",INTERNAL://" + INTERNAL),
        ADVERTISED);
  }

  String bootstrapServers() {
    return getHost() + ":" + getMappedPort(PORT);
  }

  void createTopic(String topic) {
    run(
        BIN
            + "kafka-topics.sh --bootstrap-server "
            + INTERNAL
            + " --create --if-not-exists --partitions 1 --replication-factor 1 --topic "
            + topic);
  }

  void produce(String topic, String key, String value) {
    String file = "/tmp/message-" + System.nanoTime();
    copyFileToContainer(Transferable.of(key + "\t" + value + "\n"), file);
    run(
        BIN
            + "kafka-console-producer.sh --bootstrap-server "
            + INTERNAL
            + " --topic "
            + topic
            + " --property parse.key=true --producer-property acks=all < "
            + file);
  }

  private void run(String command) {
    try {
      ExecResult result = execInContainer("sh", "-c", command);
      if (result.getExitCode() != 0) {
        throw new IllegalStateException(
            "Kafka failed to run " + command + ": " + result.getStderr());
      }
    } catch (IOException e) {
      throw new IllegalStateException("could not run " + command + " in Kafka", e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("interrupted while running " + command + " in Kafka", e);
    }
  }
}
