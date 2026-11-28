<!--
    Licensed to the Apache Software Foundation (ASF) under one or more
    contributor license agreements.  See the NOTICE file distributed with
    this work for additional information regarding copyright ownership.
    The ASF licenses this file to You under the Apache License, Version 2.0
    (the "License"); you may not use this file except in compliance with
    the License.  You may obtain a copy of the License at

    http://www.apache.org/licenses/LICENSE-2.0

    Unless required by applicable law or agreed to in writing, software
    distributed under the License is distributed on an "AS IS" BASIS,
    WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
    See the License for the specific language governing permissions and
    limitations under the License.
-->

# Apache Seata (incubating) Java Samples

**English** | [简体中文](README_CN.md)

These examples show how Java applications start a distributed transaction and what happens when a participant fails. To see both outcomes in one run, start with the Spring Saga example below. To explore a particular transaction mode or framework, use the [sample directory](#sample-directory).

Apache Seata (incubating) is an effort undergoing incubation at the Apache
Software Foundation (ASF), sponsored by the Apache Incubator PMC.

Incubation is required of all newly accepted projects until a further review
indicates that the infrastructure, communications, and decision making process
have stabilized in a manner consistent with other successful ASF projects.

While incubation status is not necessarily a reflection of the completeness
or stability of the code, it does indicate that the project has yet to be
fully endorsed by the ASF. See [DISCLAIMER](DISCLAIMER).

## Quick start: run a Saga and see it compensate

The [Spring Saga sample](saga-sample/spring-seata-saga) reduces inventory and then a balance. It uses an in-memory H2 database for the state machine and connects directly to a Seata Server. For this walkthrough, use Git, Bash, JDK 17, Maven 3.9 and Seata Server 2.3.0. The server version matches the client in the [sample POM](saga-sample/spring-seata-saga/pom.xml).

1. **Start the transaction coordinator.** Download and unpack `apache-seata-2.3.0-incubating-bin.tar.gz` from the [Apache release archive](https://archive.apache.org/dist/incubator/seata/2.3.0/). From the extracted distribution directory, run:

   ```bash
   cd seata-server
   bash bin/seata-server.sh start -h 127.0.0.1 -p 8091 -m file
   ```

   Wait for the server to listen on port `8091`. The sample's [file.conf](saga-sample/spring-seata-saga/src/main/resources/file.conf) maps `my_test_tx_group` to the `default` cluster at `127.0.0.1:8091`.

2. **Build and run the sample.** In a second terminal, run:

   ```bash
   git clone https://github.com/apache/incubator-seata-samples.git
   cd incubator-seata-samples
   mvn -f saga-sample/spring-seata-saga/pom.xml package
   java -jar saga-sample/spring-seata-saga/target/spring-seata-saga-2.3.0.jar
   ```

3. **Check the outcome.** Look for `saga transaction commit succeed.` twice, once for synchronous execution and once for asynchronous execution. The final run deliberately fails the balance step. The line `saga transaction compensate succeed.` confirms that compensation completed. Each message includes a transaction ID (XID).

   To follow the code, open [SagaTransactionStarter.java](saga-sample/spring-seata-saga/src/main/java/org/apache/seata/SagaTransactionStarter.java) and find `mockReduceBalanceFail`. Follow the balance step's `Catch` transition to `CompensationTrigger` in the [state machine definition](saga-sample/spring-seata-saga/src/main/resources/statelang/reduce_inventory_and_balance.json). The [action implementations](saga-sample/spring-seata-saga/src/main/java/org/apache/seata/action/impl) contain the forward and compensating methods.

   When finished, press Ctrl+C if the sample is still running. From the distribution's `seata-server` directory, run `bash bin/seata-server.sh stop` to stop the local coordinator.

## Sample directory

| Directory | What to explore |
| --- | --- |
| [at-sample/](at-sample) | Automatic transaction (AT) examples using JDBC, Spring, Dubbo and MyBatis. [BusinessService.java](at-sample/at-api/src/main/java/org/apache/seata/api/BusinessService.java) shows explicit begin, commit and rollback calls. The [Dubbo walkthrough](at-sample/dubbo-samples-seata/README.md) covers database setup for a multi-service example. |
| [tcc-sample/](tcc-sample) | Try, Confirm and Cancel operations. In the [Spring/Dubbo example](tcc-sample/spring-dubbo-seata-tcc), start with the consumer that initiates the transaction, then follow the participant actions in the provider. A Spring Boot/SOFA RPC variant is also available. |
| [saga-sample/](saga-sample) | JSON state machines and compensation. Compare the single-process Spring client above with the [Dubbo consumer/provider version](saga-sample/spring-seata-dubbo-saga). |
| [saga-annotation-sample/](saga-annotation-sample) | Annotation-based compensation. Follow [SagaTransactionService](saga-annotation-sample/src/main/java/org/apache/seata/service/SagaTransactionService.java) into the [annotated actions](saga-annotation-sample/src/main/java/org/apache/seata/action/impl). |
| [xa-sample/](xa-sample/springboot-feign-seata-xa) | XA transactions across Spring Boot services using Feign. The [business service](xa-sample/springboot-feign-seata-xa/springboot-feign-seata-business) initiates the purchase across the storage, order and account services. |
| [e2e-test/](e2e-test) | The builder prepares container images and test definitions, and the runner executes scenarios described by each participating sample's `seata-e2e.yaml`. See the [English](e2e-test/README-EN.md) or [Chinese](e2e-test/README-CN.md) guide. |

The [CI workflows](.github/workflows) build the examples and run E2E checks. The [copyright template](style/copyright) is used for source headers.

## Working with another sample

- **Choose its POM.** The [root POM](pom.xml) aggregates only `saga-annotation-sample`. For the other projects, import the chosen sample's POM into your IDE or pass its path to Maven with `-f`. Check that POM for the project's Seata and framework versions.
- **Check its infrastructure and startup order.** For example, the [Spring Boot/Dubbo AT scenario](at-sample/springboot-dubbo-seata/seata-e2e.yaml) uses MySQL, ZooKeeper and Seata Server. Bring up account and storage, then order, then business. The single-process Saga client above only needs the coordinator.
- **Add a sample.** Place it under the matching transaction mode, name the integration for its framework stack (for example, `springboot-dubbo-seata`), and declare its dependencies in its own Maven project. See the [contribution guide](CONTRIBUTING.md) and the [Seata transaction walkthrough](https://seata.apache.org/docs/user/quickstart/).

For dependency licensing and the restrictions on distributing MySQL-based sample
binaries, see [source license checks](.github/LICENSE-CHECKS.md#dependency-coverage-and-review).
