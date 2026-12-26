# Komobo

Control remoto Bluetooth para pasar las páginas de un Kobo desde un teléfono Android.

## Sobre este proyecto

Reconstrucción del prototipo inicial de **kokseen1**, hecha porque no tengo la facilidad de comprar un control remoto, ni oficial ni de terceros.

- Disponible en español e inglés.
- Modo día y modo oscuro.

Probado con un Kobo Clara BW y un Samsung Galaxy S25 Ultra con Android 17. Requiere Android 9 o superior y un teléfono que admita el modo HID por Bluetooth.

**Actualización:** He revisado la primera versión y corregí algunas cosas que no me gustaron, entre ellas la apariencia.

## Instalación

1. Descarga `komobo.apk` desde [Releases](../../releases/latest) e instálalo. Android pedirá permiso para instalar desde fuentes desconocidas. Si no deja actualizar encima de una versión anterior, desinstala la anterior primero.
2. Abre la app y concede los permisos de Bluetooth ("Dispositivos cercanos") y de notificaciones.

## Configuración

1. Activa el Bluetooth en el Kobo y en el teléfono.
2. Desde los ajustes de Bluetooth del Kobo, busca tu teléfono y empareja ambos dispositivos.
3. En Komobo, entra en **Ajustes → Cambiar dispositivo** y selecciona tu Kobo. Es imprescindible: sin esto no conecta.
4. Revisa las acciones de los botones de volumen (por defecto, subir es página anterior y bajar es página siguiente) y toca **Listo**.

## Uso

Cuando el estado diga **Conectado**, abre un libro en el Kobo y pasa las páginas con los botones de la pantalla o con los botones físicos de volumen, también con la pantalla apagada. Si no conecta solo, toca **Reconectar**.

El botón **Bloquear / desbloquear Kobo** bloquea la pantalla del Kobo y la despierta.

## Notas

- Con el Bluetooth activado, el Kobo puede encender el Wi-Fi y tardar más en despertar. Pasa aunque Komobo no esté conectado.
- Los botones de volumen con la pantalla apagada se comprobaron en el Samsung Galaxy S25 Ultra; en otros teléfonos pueden comportarse distinto.
- Si te pasa como a mi y la app se queda en "Iniciando…" y no conecta, prueba reiniciando el teléfono (esto arregla el 90% de los problemas que experimentes con tu celular en general).

## Capturas de pantalla

Aquí puedes ver cómo luce la aplicación:

<img width="1568" height="1600" alt="WhatsApp-Image-2026-12-26-at-13 49 08" src="https://github.com/user-attachments/assets/c69703f2-9701-4d88-bace-d8f16deb16d9" />

<p align="center">
 Versión anterior / Actual
</p>

<img width="1568" height="1600" alt="ol" src="https://github.com/user-attachments/assets/50c3f856-4b2c-42ec-b2b2-baacd4ba2d89" />

<p align="center">
 Español / Inglés
</p>

 <img width="1568" height="1600" alt="efg" src="https://github.com/user-attachments/assets/cf400df4-9d5e-4162-9164-e8db1f87d516" />

<p align="center">
 Modo Claro / Modo Oscuro
</p>


## Audiolibros

De manera totalmente accidental, descubrí que también funciona con audiolibros y que no hay problema al conectar en simultáneo los audífonos y Komobo. Con un audiolibro en reproducción, los botones Siguiente y Anterior adelantan y retroceden 30 segundos, siempre y cuando se use el reproductor oficial de Kobo; de lo contrario, si se usa el reproductor básico, pasan de un capítulo a otro.
_Cabe aclarar que Komobo no controla la pausa ni el volumen: no los incluí porque el volumen lo manejé directamente desde mis audífonos de forma natural, y como el botón de pausa tampoco viene en los controles oficiales, no me pareció necesario incluirlo. (Claro, lo digo desde mi punto de vista, ya que en realidad no consumo audiolibros)._

## Créditos

Basado en el prototipo inicial de **kokseen1**. Proyecto independiente, no afiliado a Rakuten Kobo.


