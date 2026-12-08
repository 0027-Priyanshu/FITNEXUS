package com.example.fitnexus.network;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.util.concurrent.TimeUnit;
import okhttp3.OkHttpClient;
import okhttp3.logging.HttpLoggingInterceptor;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;

public final class ApiClientFactory {

    private static final Gson SHARED_GSON = new GsonBuilder().create();

    private ApiClientFactory() {}

    public static Gson gson() {
        return SHARED_GSON;
    }

    public static FitnexusApiService create(String baseUrl) {
        HttpLoggingInterceptor logging = new HttpLoggingInterceptor();
        logging.setLevel(HttpLoggingInterceptor.Level.BASIC);

        OkHttpClient client = new OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .writeTimeout(15, TimeUnit.SECONDS)
                .addInterceptor(logging)
                .build();

        Retrofit retrofit = new Retrofit.Builder()
                .baseUrl(ServerConfigStore.normalizeUrl(baseUrl))
                .client(client)
                .addConverterFactory(GsonConverterFactory.create(SHARED_GSON))
                .build();

        return retrofit.create(FitnexusApiService.class);
    }
}
