package com.baverelci.accessgrab.network

import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Query
import java.util.concurrent.TimeUnit

interface AccessGrabService {

    @POST("api/extract")
    suspend fun extractMedia(
        @Body request: ExtractRequest,
        @Header("X-AccessGrab-Key") apiKey: String = AccessGrabApi.API_KEY
    ): ExtractResponse

    @POST("api/search")
    suspend fun searchMedia(
        @Body request: SearchRequest,
        @Header("X-AccessGrab-Key") apiKey: String = AccessGrabApi.API_KEY
    ): SearchResponse

    @GET("api/version")
    suspend fun getLatestVersion(): UpdateInfo

    @POST("api/report-log")
    suspend fun reportClientLog(
        @Body request: LogReportRequest,
        @Header("X-AccessGrab-Key") apiKey: String = AccessGrabApi.API_KEY
    ): LogReportResponse

    @GET("api/announcement")
    suspend fun getAnnouncement(): AnnouncementInfo

    @POST("api/feedback")
    suspend fun sendFeedback(
        @Body request: FeedbackRequest,
        @Header("X-AccessGrab-Key") apiKey: String = AccessGrabApi.API_KEY
    ): FeedbackResponse

    @POST("api/playlist")
    suspend fun extractPlaylist(
        @Body request: ExtractRequest,
        @Header("X-AccessGrab-Key") apiKey: String = AccessGrabApi.API_KEY
    ): SearchResponse

    @POST("api/transcript")
    suspend fun getTranscript(
        @Body request: ExtractRequest,
        @Header("X-AccessGrab-Key") apiKey: String = AccessGrabApi.API_KEY
    ): TranscriptResponse

    @POST("api/recognize")
    suspend fun recognizeMusic(
        @Body request: RecognizeRequest,
        @Header("X-AccessGrab-Key") apiKey: String = AccessGrabApi.API_KEY
    ): RecognizeResponse

    @POST("api/related")
    suspend fun getRelatedVideos(
        @Body request: RelatedRequest,
        @Header("X-AccessGrab-Key") apiKey: String = AccessGrabApi.API_KEY
    ): SearchResponse

    @POST("api/lyrics")
    suspend fun getSongLyrics(
        @Body request: LyricsRequest,
        @Header("X-AccessGrab-Key") apiKey: String = AccessGrabApi.API_KEY
    ): LyricsResponse

    @POST("api/summarize")
    suspend fun summarizeVideo(
        @Body request: ExtractRequest,
        @Header("X-AccessGrab-Key") apiKey: String = AccessGrabApi.API_KEY
    ): TranscriptResponse

    @GET("api/radio/stations")
    suspend fun getRadioStations(
        @Query("category") category: String = "popular",
        @Query("query") query: String = "",
        @Query("limit") limit: Int = 30,
        @Header("X-AccessGrab-Key") apiKey: String = AccessGrabApi.API_KEY
    ): RadioStationsResponse

    @POST("api/radio/recognize")
    suspend fun recognizeRadioSong(
        @Body request: ExtractRequest,
        @Header("X-AccessGrab-Key") apiKey: String = AccessGrabApi.API_KEY
    ): RecognizeResponse
}

object AccessGrabApi {
    const val BASE_URL = "https://baverelci.com.tr/accessgrab/"
    const val API_KEY = "ag_baver_accessgrab_2026_key"

    private val okHttpClient by lazy {
        val logging = HttpLoggingInterceptor().apply {
            level = HttpLoggingInterceptor.Level.BASIC
        }

        OkHttpClient.Builder()
            .addInterceptor(logging)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    private val retrofit by lazy {
        Retrofit.Builder()
            .baseUrl(BASE_URL)
            .client(okHttpClient)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
    }

    val service: AccessGrabService by lazy {
        retrofit.create(AccessGrabService::class.java)
    }

    fun buildDownloadUrl(mediaUrl: String, format: String, quality: String? = null): String {
        val encodedUrl = java.net.URLEncoder.encode(mediaUrl, "UTF-8")
        val qualityParam = if (!quality.isNullOrBlank()) "&quality=$quality" else ""
        return "${BASE_URL}api/download?url=$encodedUrl&format=$format$qualityParam&key=$API_KEY"
    }

    fun buildPreviewUrl(mediaUrl: String, quality: String = "hd", nextUrl: String? = null): String {
        val encodedUrl = java.net.URLEncoder.encode(mediaUrl, "UTF-8")
        val nextParam = if (!nextUrl.isNullOrBlank()) {
            "&next_url=" + java.net.URLEncoder.encode(nextUrl, "UTF-8")
        } else ""
        return "${BASE_URL}api/preview?url=$encodedUrl&quality=$quality$nextParam&key=$API_KEY"
    }

    fun buildRadioStreamUrl(rawRadioUrl: String): String {
        val encoded = java.net.URLEncoder.encode(rawRadioUrl, "UTF-8")
        return "${BASE_URL}api/radio/stream?url=$encoded&key=$API_KEY"
    }
}
