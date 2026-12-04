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
package org.apache.seata.action.impl;

import javax.sql.DataSource;

import org.apache.seata.provider.action.InventoryAction;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.Assert;

/** Inventory for the one product in the purchase example. */
public class InventoryLedger implements InventoryAction {

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;

    public InventoryLedger(DataSource dataSource) {
        jdbc = new JdbcTemplate(dataSource);
        transaction = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Override
    public boolean reduce(String businessKey, int count) {
        validateDeduction(businessKey, count);
        return transaction.execute(status -> {
            int available = lockStock();
            Receipt receipt = findReceipt(businessKey);
            if (receipt != null) {
                receipt.checkQuantity(count);
                if (receipt.quantity == null) {
                    // An empty compensation arrived first. Remember the late request's arguments.
                    jdbc.update("UPDATE saga_inventory_receipt SET quantity = ? WHERE business_key = ?",
                            count, businessKey);
                }
                return receipt.outcome == Outcome.APPLIED;
            }

            boolean applied = available >= count;
            if (applied) {
                jdbc.update("UPDATE saga_inventory SET available = available - ? WHERE id = 1", count);
            }
            insertReceipt(businessKey, count, applied ? Outcome.APPLIED : Outcome.REJECTED);
            return applied;
        });
    }

    @Override
    public boolean compensateReduce(String businessKey) {
        Assert.hasText(businessKey, "businessKey must not be blank");
        return transaction.execute(status -> {
            lockStock();
            Receipt receipt = findReceipt(businessKey);
            if (receipt == null) {
                insertReceipt(businessKey, null, Outcome.CANCELLED);
            } else if (receipt.outcome == Outcome.APPLIED) {
                jdbc.update("UPDATE saga_inventory SET available = available + ? WHERE id = 1", receipt.quantity);
                jdbc.update("UPDATE saga_inventory_receipt SET outcome = 'RESTORED' WHERE business_key = ?",
                        businessKey);
            }
            return true;
        });
    }

    /** Returns null until the inventory database contains a decision for this operation. */
    public Boolean findDeduction(String businessKey, int count) {
        validateDeduction(businessKey, count);
        Receipt receipt = findReceipt(businessKey);
        if (receipt == null) {
            return null;
        }
        receipt.checkQuantity(count);
        return receipt.outcome == Outcome.APPLIED;
    }

    /** Returns null until the receipt establishes that no deduction remains to be undone. */
    public Boolean findCompensation(String businessKey) {
        Assert.hasText(businessKey, "businessKey must not be blank");
        Receipt receipt = findReceipt(businessKey);
        if (receipt == null || receipt.outcome == Outcome.APPLIED) {
            return null;
        }
        return true;
    }

    private static void validateDeduction(String businessKey, int count) {
        Assert.hasText(businessKey, "businessKey must not be blank");
        Assert.isTrue(count > 0, "count must be positive");
    }

    private int lockStock() {
        // Take the same lock for both commands, including when the receipt does not exist yet.
        return jdbc.queryForObject("SELECT available FROM saga_inventory WHERE id = 1 FOR UPDATE", Integer.class);
    }

    private Receipt findReceipt(String businessKey) {
        return jdbc.query("SELECT quantity, outcome FROM saga_inventory_receipt WHERE business_key = ?",
                result -> {
                    if (!result.next()) {
                        return null;
                    }
                    return new Receipt(result.getObject("quantity", Integer.class),
                            Outcome.valueOf(result.getString("outcome")));
                },
                businessKey);
    }

    private void insertReceipt(String businessKey, Integer quantity, Outcome outcome) {
        jdbc.update("INSERT INTO saga_inventory_receipt (business_key, quantity, outcome) VALUES (?, ?, ?)",
                businessKey, quantity, outcome.name());
    }

    private enum Outcome {
        APPLIED, REJECTED, CANCELLED, RESTORED
    }

    private static class Receipt {
        final Integer quantity;
        final Outcome outcome;

        Receipt(Integer quantity, Outcome outcome) {
            this.quantity = quantity;
            this.outcome = outcome;
        }

        void checkQuantity(int count) {
            Assert.isTrue(quantity == null || quantity == count, "businessKey reused with a different count");
        }
    }
}
