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

# Apache Seata (incubating) Java 示例

[English](README.md) | **简体中文**

这些示例演示了 Java 应用如何发起分布式事务，以及某个参与者执行失败后会发生什么。下面的 Spring Saga 示例运行一次即可看到提交和补偿两种结果。如果想了解特定事务模式或框架，可以直接查看[示例目录](#示例目录)。

## 快速入门：运行 Saga 并观察补偿

[Spring Saga 示例](saga-sample/spring-seata-saga)先扣减库存，再扣减余额。状态机使用内存 H2 数据库，客户端直接连接 Seata Server。请准备 Git、Bash、JDK 17、Maven 3.9 和 Seata Server 2.3.0。服务端版本与[示例 POM](saga-sample/spring-seata-saga/pom.xml) 中的客户端版本一致。

1. **启动事务协调器。** 从 [Apache 发行归档](https://archive.apache.org/dist/incubator/seata/2.3.0/)下载并解压 `apache-seata-2.3.0-incubating-bin.tar.gz`。进入解压后的发行目录，运行以下命令：

   ```bash
   cd seata-server
   bash bin/seata-server.sh start -h 127.0.0.1 -p 8091 -m file
   ```

   等待服务端开始监听 `8091` 端口。示例的 [file.conf](saga-sample/spring-seata-saga/src/main/resources/file.conf) 将事务分组 `my_test_tx_group` 映射到 `default` 集群，地址为 `127.0.0.1:8091`。

2. **构建并运行示例。** 打开第二个终端，运行以下命令：

   ```bash
   git clone https://github.com/apache/incubator-seata-samples.git
   cd incubator-seata-samples
   mvn -f saga-sample/spring-seata-saga/pom.xml package
   java -jar saga-sample/spring-seata-saga/target/spring-seata-saga-2.3.0.jar
   ```

3. **核对运行结果。** 日志中会出现两次 `saga transaction commit succeed.`，分别对应同步执行和异步执行。最后一次执行会故意让扣减余额失败。看到 `saga transaction compensate succeed.` 表示补偿已完成。每条消息都包含对应的事务 ID（XID）。

   阅读代码时，先在 [SagaTransactionStarter.java](saga-sample/spring-seata-saga/src/main/java/org/apache/seata/SagaTransactionStarter.java) 中找到 `mockReduceBalanceFail`，再查看[状态机定义](saga-sample/spring-seata-saga/src/main/resources/statelang/reduce_inventory_and_balance.json)中扣减余额步骤如何通过 `Catch` 转到 `CompensationTrigger`。正向操作与对应的补偿方法都在[业务动作实现](saga-sample/spring-seata-saga/src/main/java/org/apache/seata/action/impl)中。

   如果示例进程仍在运行，按 Ctrl+C 退出。回到发行包的 `seata-server` 目录，运行 `bash bin/seata-server.sh stop`，停止本地事务协调器。

## 示例目录

| 目录 | 阅读指引 |
| --- | --- |
| [at-sample/](at-sample) | 使用 JDBC、Spring、Dubbo 和 MyBatis 的 AT 模式示例。[BusinessService.java](at-sample/at-api/src/main/java/org/apache/seata/api/BusinessService.java) 展示了如何显式开启、提交和回滚事务。[Dubbo 示例指南](at-sample/dubbo-samples-seata/README.md)介绍了多服务示例所需的数据库配置。 |
| [tcc-sample/](tcc-sample) | 演示 TCC 的 Try、Confirm 和 Cancel 操作。阅读 [Spring/Dubbo 示例](tcc-sample/spring-dubbo-seata-tcc)时，可先看消费端如何发起事务，再到提供端查看参与者的操作。目录中还包含 Spring Boot/SOFA RPC 示例。 |
| [saga-sample/](saga-sample) | 使用 JSON 定义状态机及其补偿流程。可以对照上面的单进程 Spring 客户端与 [Dubbo 消费端和提供端示例](saga-sample/spring-seata-dubbo-saga)，了解两种组织方式。 |
| [saga-annotation-sample/](saga-annotation-sample) | 基于注解的 Saga 补偿。从 [SagaTransactionService](saga-annotation-sample/src/main/java/org/apache/seata/service/SagaTransactionService.java) 入手，再查看[使用注解的业务动作](saga-annotation-sample/src/main/java/org/apache/seata/action/impl)。 |
| [xa-sample/](xa-sample/springboot-feign-seata-xa) | 使用 Feign 在多个 Spring Boot 服务间执行 XA 事务。[业务服务](xa-sample/springboot-feign-seata-xa/springboot-feign-seata-business)发起购买流程，涉及库存、订单和账户服务。 |
| [e2e-test/](e2e-test) | 构建工具准备容器镜像和测试定义，运行工具执行各示例在 `seata-e2e.yaml` 中声明的场景。详见[英文指南](e2e-test/README-EN.md)或[中文指南](e2e-test/README-CN.md)。 |

[CI 工作流](.github/workflows)负责编译示例并运行端到端测试。源文件的版权声明可参考[版权模板](style/copyright)。

## 运行其他示例

- **选择示例的 POM。** [根 POM](pom.xml) 只聚合 `saga-annotation-sample`。对于其他项目，请将对应示例的 POM 导入 IDE，或用 Maven 的 `-f` 参数指定其路径。示例使用的 Seata 版本和框架版本也在该 POM 中。
- **确认所需服务和启动顺序。** 例如，[Spring Boot/Dubbo AT 示例](at-sample/springboot-dubbo-seata/seata-e2e.yaml)依赖 MySQL、ZooKeeper 和 Seata Server。先启动账户和库存服务，再启动订单服务，最后启动业务服务。前面的单进程 Saga 客户端只需连接事务协调器。
- **添加示例。** 将示例放入对应事务模式的目录，按集成的框架组合命名（例如 `springboot-dubbo-seata`），并在示例自己的 Maven 项目中声明依赖。详见[贡献指南](CONTRIBUTING_CN.md)和 [Seata 分布式事务快速入门](https://seata.apache.org/zh-cn/docs/user/quickstart/)。
