package com.paylink.paylink.billers.adapter;

import java.time.Duration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

final class AdapterHttp {
    private AdapterHttp() { }
    static RestClient client(String baseUrl,long timeoutMs) {
        SimpleClientHttpRequestFactory f=new SimpleClientHttpRequestFactory();
        f.setConnectTimeout(Duration.ofMillis(timeoutMs)); f.setReadTimeout(Duration.ofMillis(timeoutMs));
        return RestClient.builder().baseUrl(baseUrl).requestFactory(f).build();
    }
    static BillerIntegrationException failure(String biller,ResourceAccessException e) {
        return new BillerIntegrationException(biller,"BILLER_TIMEOUT","Biller did not respond within the configured timeout",true,e);
    }
    static BillerIntegrationException httpFailure(String biller,RestClientResponseException e) {
        return new BillerIntegrationException(biller,"BILLER_HTTP_"+e.getStatusCode().value(),"Biller returned HTTP "+e.getStatusCode().value(),false,e);
    }
}
