package com.carservice.push;

import static com.carservice.support.Bodies.newWork;
import static com.carservice.support.Bodies.pushDevice;
import static com.carservice.support.Bodies.with;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.carservice.support.ApiClient;
import com.carservice.support.PushServer;
import com.carservice.support.Session;
import com.carservice.support.TestShops;
import java.util.List;
import java.util.UUID;

/** What the phones of one shop say. Each has an address of its own at a server that stands in for Google. */
final class Phones {

    private final ApiClient api;
    private final TestShops shops;
    private final PushServer server;
    private final Session witness;
    private final String witnessPhone;
    private int jobs;

    /** @param owner of the shop. A colleague who has nothing to do is added */
    Phones(ApiClient api, TestShops shops, PushServer server, Session owner) {
        this.api = api;
        this.shops = shops;
        this.server = server;
        this.witness = shops.addColleague(owner, "MECHANIC", "Zoe Martor");
        this.witnessPhone = add(witness);
    }

    /** @return the address of a new phone of theirs */
    String add(Session colleague) {
        String address = "phone-" + UUID.randomUUID();
        api.put("/users/me/push-device")
                .as(shops.signInOnMobile(colleague.email(), colleague.password()))
                .json(pushDevice("ANDROID", address))
                .send()
                .expect(204);
        return address;
    }

    /** Sentence and page of every message so far. */
    List<String> saidOn(String phone) {
        return server.messagesTo(phone).stream()
                .map(message -> message.json().get("message"))
                .map(message -> message.get("notification").get("body").stringValue() + " "
                        + message.get("data").get("path").stringValue())
                .toList();
    }

    /** Messages of a shop go out one after the other, so once this one has arrived, nothing from before is on its way. */
    void waitForAll(Session owner) {
        jobs++;
        api.post("/service-records")
                .as(owner)
                .json(with(newWork(shops.addVehicle(owner), witness.userId()), "status", "DRAFT"))
                .send()
                .expect(201);
        await().untilAsserted(() -> assertThat(saidOn(witnessPhone))
                .filteredOn(said -> said.contains("/service-records/"))
                .hasSize(jobs));
    }

    /** Of the one who has nothing to do. */
    List<String> saidToTheWitness() {
        return saidOn(witnessPhone).stream()
                .filter(said -> !said.contains("/service-records/"))
                .toList();
    }
}
