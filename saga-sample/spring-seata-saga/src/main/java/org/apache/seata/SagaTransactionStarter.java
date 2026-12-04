/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.seata;

import org.apache.seata.saga.engine.AsyncCallback;
import org.apache.seata.saga.engine.StateMachineEngine;
import org.apache.seata.saga.proctrl.ProcessContext;
import org.apache.seata.saga.statelang.domain.ExecutionStatus;
import org.apache.seata.saga.statelang.domain.StateMachineInstance;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.support.AbstractApplicationContext;
import org.springframework.context.support.ClassPathXmlApplicationContext;
import org.springframework.util.Assert;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.apache.seata.e2e.E2EUtil.isInE2ETest;
import static org.apache.seata.e2e.E2EUtil.writeE2EResFile;

public class SagaTransactionStarter {

    private static final Logger LOGGER = LoggerFactory.getLogger(SagaTransactionStarter.class);

    public static void main(String[] args) throws Exception {
        if (isInE2ETest()) {
            // wait seata-server
            Thread.sleep(5000);
        }
        AbstractApplicationContext applicationContext = new ClassPathXmlApplicationContext(new String[]{"spring/seata-saga.xml"});
        applicationContext.start();

        StateMachineEngine stateMachineEngine = (StateMachineEngine) applicationContext.getBean("stateMachineEngine");

        transactionCommittedDemo(stateMachineEngine);

        transactionCompensatedDemo(stateMachineEngine);
    }

    private static void transactionCommittedDemo(StateMachineEngine stateMachineEngine) {

        String businessKey = UUID.randomUUID().toString();

        //sync test
        StateMachineInstance inst = stateMachineEngine.startWithBusinessKey("reduceInventoryAndBalance", null,
                businessKey, orderParams(businessKey));

        Assert.isTrue(ExecutionStatus.SU.equals(inst.getStatus()),
                "saga transaction execute failed. XID: " + inst.getId());
        LOGGER.info("saga transaction commit succeed. XID: " + inst.getId());

        inst = stateMachineEngine.getStateMachineConfig().getStateLogStore().getStateMachineInstanceByBusinessKey(
                businessKey, null);
        Assert.isTrue(ExecutionStatus.SU.equals(inst.getStatus()),
                "saga transaction execute failed. XID: " + inst.getId());

        //async test
        String asyncBusinessKey = UUID.randomUUID().toString();
        inst = startAsyncAndAwait(stateMachineEngine, asyncBusinessKey, orderParams(asyncBusinessKey));

        Assert.isTrue(ExecutionStatus.SU.equals(inst.getStatus()),
                "saga transaction execute failed. XID: " + inst.getId());

        if (isInE2ETest()) {
            String res =  "{\"res\": \"commit\"}";
            writeE2EResFile(res, "commit.yaml");
        }
        LOGGER.info("saga transaction commit succeed. XID: " + inst.getId());
    }

    private static void transactionCompensatedDemo(StateMachineEngine stateMachineEngine) {
        String businessKey = UUID.randomUUID().toString();
        Map<String, Object> startParams = orderParams(businessKey);
        startParams.put("mockReduceBalanceFail", "true");

        //async test
        StateMachineInstance inst = startAsyncAndAwait(stateMachineEngine, businessKey, startParams);

        Assert.isTrue(ExecutionStatus.SU.equals(inst.getCompensationStatus()),
                "saga transaction compensate failed. XID: " + inst.getId());
        if (isInE2ETest()) {
            String res =  "{\"res\": \"rollback\"}";
            writeE2EResFile(res, "rollback.yaml");
        }
        LOGGER.info("saga transaction compensate succeed. XID: " + inst.getId());
    }

    private static Map<String, Object> orderParams(String businessKey) {
        Map<String, Object> startParams = new HashMap<>(4);
        startParams.put("businessKey", businessKey);
        startParams.put("count", 10);
        startParams.put("amount", new BigDecimal("100"));
        return startParams;
    }

    private static StateMachineInstance startAsyncAndAwait(StateMachineEngine engine, String businessKey,
                                                            Map<String, Object> params) {
        CountDownLatch finished = new CountDownLatch(1);
        AsyncCallback callback = new AsyncCallback() {
            @Override
            public void onFinished(ProcessContext context, StateMachineInstance instance) {
                finished.countDown();
            }

            @Override
            public void onError(ProcessContext context, StateMachineInstance instance, Exception exp) {
                finished.countDown();
            }
        };
        StateMachineInstance instance = engine.startWithBusinessKeyAsync(
                "reduceInventoryAndBalance", null, businessKey, params, callback);
        try {
            if (!finished.await(60, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Timed out waiting for Saga completion: " + businessKey);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for Saga completion: " + businessKey, e);
        }
        return instance;
    }
}
