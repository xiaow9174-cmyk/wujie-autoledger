package com.autoledger.portability

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.autoledger.data.local.AppDatabase
import com.autoledger.data.model.TransactionType
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate
import android.graphics.BitmapFactory

@RunWith(AndroidJUnit4::class)
class WorkbookDeviceTest {
    private val instrumentation=InstrumentationRegistry.getInstrumentation()
    private fun fixture(name:String):CsvImportDocument {
        assumeTrue("Optional local test fixture",name in instrumentation.context.assets.list("").orEmpty())
        return instrumentation.context.assets.open(name).use { WorkbookImportReader.read(it,name).first() }
    }
    @Test fun wechatWorkbookParsesOnAndroidAndImportsOnlyIntoIsolatedDatabase()=runBlocking {
        val doc=fixture("wechat.xlsx");val adapter=ImportAdapters.detect(doc);assertEquals("wechat",adapter.id)
        val parsed=adapter.parse(doc,ImportOptions(CsvColumnDetector.detect(doc.headers)))
        assertEquals(158,parsed.records.size);assertTrue(parsed.problems.toString(),parsed.problems.isEmpty());assertEquals(7,parsed.records.count { it.direction==TransactionType.REFUND })
        val db=Room.inMemoryDatabaseBuilder(instrumentation.targetContext,AppDatabase::class.java).build()
        try {
            val repo=ImportRepository(db);assertTrue(db.exchangeDao().transactions().isEmpty())
            assertEquals(158,repo.import(parsed.records,true,emptyMap()).inserted)
            assertEquals(158,repo.duplicates(parsed.records));assertEquals(0,repo.import(parsed.records,true,emptyMap()).inserted)
            assertEquals(158,db.exchangeDao().transactions().size)
            val directory=File(instrumentation.targetContext.cacheDir,"portability-verification")
            val images=BillImageExporter.render(db.exchangeDao().transactions(),ExchangeRange(LocalDate.of(2026,8,26),LocalDate.of(2026,9,26)),directory)
            assertEquals(5,images.size)
            images.forEach { file -> val options=BitmapFactory.Options().apply { inJustDecodeBounds=true };BitmapFactory.decodeFile(file.absolutePath,options);assertEquals(1080,options.outWidth);assertTrue(options.outHeight<=5218) }
        } finally { db.close() }
    }
    @Test fun alipayFileDecodesAndKeepsExternalIdsOnAndroid()=runBlocking {
        val doc=fixture("alipay.csv");assertEquals("GB18030",doc.encoding);val adapter=ImportAdapters.detect(doc);assertEquals("alipay",adapter.id)
        val parsed=adapter.parse(doc,ImportOptions(CsvColumnDetector.detect(doc.headers)))
        assertEquals(12,parsed.records.size);assertTrue(parsed.problems.isEmpty());assertTrue(parsed.records.all { it.externalId.orEmpty().length>20 })
        val db=Room.inMemoryDatabaseBuilder(instrumentation.targetContext,AppDatabase::class.java).build()
        try { assertEquals(12,ImportRepository(db).import(parsed.records,true,emptyMap()).inserted) } finally { db.close() }
    }
}
